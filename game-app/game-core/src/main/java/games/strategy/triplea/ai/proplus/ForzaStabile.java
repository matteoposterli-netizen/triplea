package games.strategy.triplea.ai.proplus;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.UnitUtils;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.ProPurchaseOrders;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProMatches;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import javax.annotation.Nullable;

/**
 * FORZA STABILE USA (23/12, Matteo), switch {@code forza_stabile_usa}, off, in no box, data {@value
 * #RESOURCE}:
 *
 * <ul>
 *   <li><b>purchase</b> (replaces every other order of the USA): the missing units of a fixed air
 *       and naval force, at most {@code massimo_turno} PUs a turn, then every PU left in troops and
 *       transports together: a transport only when the troops on the coast are more than the ships
 *       (in port, coming back and ordered) carry. Own factories conquered abroad get troops first;
 *   <li><b>moves</b>: with loaded transports the force is out of Hard's combat move and in the non
 *       combat move all of it goes to the main convoy, or toward it, but for the smallest escort
 *       that covers the other convoys at risk;
 *   <li><b>landings</b>: a landing whose transports the enemy beats more than {@code
 *       soglia_sbarco}, with the escort still free, waits (not beyond the network's longest wait);
 *       so does one the Axis retakes more than {@code soglia_ripresa}, unless the target is a
 *       capital. Where enemy planes can scramble against it the escort sails with it, in the combat
 *       move; no landing if they still stop it (win below {@code soglia_scramble}).
 * </ul>
 *
 * With {@code porto_sicuro_usa} (24/12, off) enemy warships within {@code passi_minaccia_porto} of
 * the home port are answered first: destroyers up to one more than them ({@code guardia_massima} at
 * most) that stay in the port and attack what enters it. Without it one submarine closed the port:
 * no troop loads and the new transports are sunk every turn.
 *
 * <p>Neither the base nor the target is fixed: the concentrated landing chooses them as before; the
 * first landing of the game is written with its zones, its target and why.
 */
public final class ForzaStabile {
  private ForzaStabile() {}

  public static final String RESOURCE = "proplus/strategia/forza-stabile.json";
  static final String TIPO = "forza_stabile";

  /** The purchase rows of the turn (the purchase may be planned on a copy of the game). */
  private static final Map<String, JsonObject> PENDENTI = new HashMap<>();

  record Config(
      String nazione,
      LinkedHashMap<String, Integer> base,
      LinkedHashMap<String, Integer> piena,
      int roundPiena,
      int massimoTurno,
      List<String> truppe,
      List<String> truppeCarri,
      int passiFlotta,
      int passiMinacciaPorto,
      int guardiaMassima,
      List<String> casa,
      int truppePerTrasporto,
      double quotaPiano,
      double sogliaSbarco,
      double sogliaRipresa,
      double sogliaScramble,
      int distanzaCasa) {

    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = ForzaStabile.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          cache =
              parse(
                  JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                      .getAsJsonObject());
        } catch (final IOException e) {
          throw new IllegalStateException("File della forza stabile non valido: " + e, e);
        }
      }
      return cache;
    }

    static Config parse(final JsonObject o) {
      final JsonObject p = o.getAsJsonObject("parametri");
      return new Config(
          v(o, "nazione").getAsString(),
          counts(v(p, "forza_base")),
          counts(v(p, "forza_piena")),
          v(p, "round_piena").getAsInt(),
          v(p, "massimo_turno").getAsInt(),
          strings(v(p, "truppe")),
          strings(v(p, "truppe_carri")),
          v(p, "passi_flotta").getAsInt(),
          v(p, "passi_minaccia_porto").getAsInt(),
          v(p, "guardia_massima").getAsInt(),
          strings(v(p, "casa")),
          v(p, "truppe_per_trasporto").getAsInt(),
          v(p, "quota_piano").getAsDouble(),
          v(p, "soglia_sbarco").getAsDouble(),
          v(p, "soglia_ripresa").getAsDouble(),
          v(p, "soglia_scramble").getAsDouble(),
          v(p, "distanza_casa").getAsInt());
    }

    private static JsonElement v(final JsonObject o, final String key) {
      return o.getAsJsonObject(key).get("valore");
    }

    private static LinkedHashMap<String, Integer> counts(final JsonElement e) {
      final LinkedHashMap<String, Integer> out = new LinkedHashMap<>();
      e.getAsJsonObject().entrySet().forEach(x -> out.put(x.getKey(), x.getValue().getAsInt()));
      return out;
    }

    private static List<String> strings(final JsonElement e) {
      final List<String> out = new ArrayList<>();
      e.getAsJsonArray().forEach(x -> out.add(x.getAsString()));
      return List.copyOf(out);
    }
  }

  static boolean attiva(@Nullable final GameState data, @Nullable final GamePlayer player) {
    return data != null
        && player != null
        && player.getName().equals(Config.get().nazione())
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.FORZA_STABILE_USA);
  }

  // ============================================================================ pure rules

  /** The force of the round. */
  static Map<String, Integer> obiettivo(final Config c, final int round) {
    return round >= c.roundPiena() ? c.piena() : c.base();
  }

  /**
   * The units of the force to buy this turn (pure): the missing ones in the data's order while they
   * fit in {@code max} PUs; the first one always, however much it costs.
   */
  static List<String> daComprare(
      final Map<String, Integer> wanted,
      final Map<String, Integer> owned,
      final Map<String, Integer> costs,
      final int max) {
    final List<String> out = new ArrayList<>();
    int spent = 0;
    for (final Map.Entry<String, Integer> e : wanted.entrySet()) {
      final int cost = costs.getOrDefault(e.getKey(), 0);
      if (cost <= 0) {
        continue;
      }
      for (int n = owned.getOrDefault(e.getKey(), 0); n < e.getValue(); n++) {
        if (!out.isEmpty() && spent + cost > max) {
          break;
        }
        out.add(e.getKey());
        spent += cost;
      }
    }
    return out;
  }

  /** What the rest of the money buys. */
  record Coppie(int trasporti, int truppe) {}

  /**
   * Troops and transports together (pure): while money is left, a transport if the troops waiting
   * are at least the places on the ships, else a troop.
   */
  static Coppie coppie(
      final int pus,
      final int troopsWaiting,
      final int places,
      final int perTransport,
      final int transportCost,
      final List<Integer> troopCosts) {
    return coppie(
        pus, troopsWaiting, new int[] {places}, 0, 0, perTransport, transportCost, troopCosts);
  }

  /**
   * As above with the ships in the turn they are in port (trasporti_ritorno_usa, corrected 24/12):
   * {@code places[k]} = the places on the ships back within {@code k + 1} turns, {@code perTurn} =
   * the troops bought in each turn meanwhile. A transport when, from the turn {@code from} on, the
   * troops are at least the places: a wait shorter than that is accepted.
   */
  static Coppie coppie(
      final int pus,
      final int troopsWaiting,
      final int[] places,
      final int perTurn,
      final int from,
      final int perTransport,
      final int transportCost,
      final List<Integer> troopCosts) {
    int left = pus;
    int transports = 0;
    int troops = 0;
    if (troopCosts.isEmpty() || transportCost <= 0 || troopCosts.stream().anyMatch(x -> x <= 0)) {
      return new Coppie(0, 0);
    }
    while (true) {
      boolean ship = false;
      for (int k = from; k < places.length; k++) {
        ship |= troopsWaiting + troops + k * perTurn >= places[k] + transports * perTransport;
      }
      final int cost = ship ? transportCost : troopCosts.get(troops % troopCosts.size());
      if (cost <= left) {
        left -= cost;
        if (ship) {
          transports++;
        } else {
          troops++;
        }
      } else {
        break;
      }
    }
    return new Coppie(transports, troops);
  }

  // ============================================================================== purchase

  /** The orders of the USA (replacing {@code base}); {@code base} unchanged when off. */
  public static Optional<ProPurchaseOrders> ordini(
      final ProData proData, final Optional<ProPurchaseOrders> base) {
    final GameState data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    try {
      return attiva(data, player) ? Optional.of(ordini(data, player, base)) : base;
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] FORZA STABILE, acquisto: " + e);
      return base;
    }
  }

  static ProPurchaseOrders ordini(final GameState data, final GamePlayer player) {
    return ordini(data, player, Optional.empty());
  }

  static ProPurchaseOrders ordini(
      final GameState data, final GamePlayer player, final Optional<ProPurchaseOrders> base) {
    final Config c = Config.get();
    final int round = data.getSequence().getRound();
    final Map<String, Integer> costs = Impegno.costiAcquisto(data, player);
    final int pus = player.getResources().getQuantity("PUs");
    // SCORTA SULLA MINACCIA: a number of fighters and PUs of warships as the minimum, then what the
    // threat asks (switch off: the force of the round)
    final boolean threat = ScortaMinaccia.attiva(data, player);
    final Map<String, Integer> wanted = obiettivo(c, threat ? 1 : round);
    final Map<String, Integer> owned = posseduti(data, player, wanted.keySet());
    final List<ProPurchaseOrders.Mandatory> mandatory = new ArrayList<>();
    // DIFESA CASA USA: with enemy troops next to home the infantry it lacks first (off: none)
    final int home = CasaUsa.fanterie(data, player, costs, pus);
    if (home > 0) {
      mandatory.add(
          new ProPurchaseOrders.Mandatory(
              "truppe_casa", List.of("infantry"), home, c.casa().get(0)));
    }
    final int homePus = home * costs.getOrDefault("infantry", 0);
    // PORTO SICURO: the home port first, its guards are not part of the force
    final int guards = guardiaPorto(data, player).size();
    final int ordered =
        Math.min(
            Math.max(0, guardiaServe(data, player) - guards),
            costs.getOrDefault("destroyer", 0) <= 0 ? 0 : (pus - homePus) / costs.get("destroyer"));
    if (ordered > 0) {
      mandatory.add(
          new ProPurchaseOrders.Mandatory(
              "guardia_porto", List.of("destroyer"), ordered, c.casa().get(0)));
    }
    final int guardPus = homePus + ordered * costs.getOrDefault("destroyer", 0);
    owned.computeIfPresent(
        "destroyer",
        (k, n) ->
            n
                - (int)
                    guardiaPorto(data, player).stream()
                        .filter(u -> "destroyer".equals(u.getType().getName()))
                        .count());
    // BOMBARDIERI PRESTO: before the escort (switch off: none)
    final boolean early = BombardieriPresto.attiva(data, player);
    final Optional<ProPurchaseOrders.Mandatory> first =
        early ? BombardieriPresto.ordine(data, player, costs, pus - guardPus) : Optional.empty();
    first.ifPresent(mandatory::add);
    final int firstPus = BombardieriSempre.spesa(first, costs);
    final int forEscort = pus - guardPus - firstPus;
    final List<String> buy =
        new ArrayList<>(
            threat
                ? ScortaMinaccia.entro(
                    ScortaMinaccia.minimo(data, player, costs),
                    costs,
                    // a part each turn: the rest goes to troops and transports
                    Math.min(ScortaMinaccia.Config.get().puTurno(), forEscort))
                : daComprare(wanted, owned, costs, Math.min(c.massimoTurno(), forEscort)));
    if (threat) {
      int free = forEscort - buy.stream().mapToInt(t -> costs.getOrDefault(t, 0)).sum();
      for (final var e : ScortaMinaccia.extra(data, player).entrySet()) {
        final int cost = costs.getOrDefault(e.getKey(), 0);
        for (int n = 0; n < e.getValue() && cost > 0 && cost <= free; n++) {
          buy.add(e.getKey());
          free -= cost;
        }
      }
      if (!early) {
        buy.addAll(
            ScortaMinaccia.terra(
                ScortaMinaccia.posseduti(data, player),
                costs,
                ScortaMinaccia.Config.get().nel(round),
                free));
      }
    }
    final Map<String, Integer> byType = new LinkedHashMap<>();
    buy.forEach(t -> byType.merge(t, 1, Integer::sum));
    byType.forEach(
        (t, n) ->
            mandatory.add(
                new ProPurchaseOrders.Mandatory("forza_" + t, List.of(t), n, c.casa().get(0))));
    int left = forEscort - buy.stream().mapToInt(t -> costs.getOrDefault(t, 0)).sum();
    final int forcePus = forEscort - left;
    // BOMBARDIERI SEMPRE: after the escort, before the troops (switch off: none)
    final Optional<ProPurchaseOrders.Mandatory> bombers =
        early ? Optional.empty() : BombardieriSempre.ordine(data, player, base, costs, left);
    bombers.ifPresent(mandatory::add);
    left -= BombardieriSempre.spesa(bombers, costs);
    final List<String> troops =
        TrasportiUsa.acceso(data, player, StrategaInterruttori.FANTERIA_CARRI_USA)
            ? c.truppeCarri()
            : c.truppe();
    // troops at the own factories abroad: no transport needed
    final List<Integer> troopCosts = troops.stream().map(t -> costs.getOrDefault(t, 0)).toList();
    final double troopCost = troopCosts.stream().mapToInt(Integer::intValue).average().orElse(0);
    final JsonObject abroad = new JsonObject();
    for (final Map.Entry<Territory, Integer> f : fabbricheFuori(data, player, c).entrySet()) {
      final int n = troopCost <= 0 ? 0 : Math.min(f.getValue(), (int) Math.floor(left / troopCost));
      if (n > 0) {
        mandatory.add(
            new ProPurchaseOrders.Mandatory(
                "truppe_" + f.getKey().getName(), troops, n, f.getKey().getName()));
        left -= (int) Math.ceil(n * troopCost);
        abroad.addProperty(f.getKey().getName(), n);
      }
    }
    // the rest: troops and transports together
    final int waiting = truppeInCosta(data, player, c);
    final int near = trasportiVicini(data, player, c);
    final int transportCost = costs.getOrDefault("transport", 0);
    final int per = c.truppePerTrasporto();
    final boolean byTurn =
        TrasportiUsa.acceso(data, player, StrategaInterruttori.TRASPORTI_RITORNO_USA);
    // NAVI PER TRUPPE: no ship for the troops of the next turns, still to be bought (switch off:
    // they count); the troops that exist have a place next turn, the ships back later do not count
    final boolean onlyReal =
        TrasportiUsa.acceso(data, player, StrategaInterruttori.NAVI_PER_TRUPPE);
    final int[] back = byTurn ? trasportiPerTurno(data, player, c, !onlyReal) : new int[] {near};
    // the troops of a turn that also buys their ships
    final double each = troopCost + (double) transportCost / per;
    final int perTurn =
        byTurn && each > 0 && !onlyReal ? (int) Math.round(Math.max(0, left) / each) : 0;
    // the British troops in America take the empty US ships in their own turn (ponte_alleato):
    // they exist, so their places are ordered too
    final int british = onlyReal ? PonteAlleato.inAttesa(data, player, per) : 0;
    final Coppie wantedPairs =
        coppie(
            Math.max(0, left),
            waiting + british,
            java.util.Arrays.stream(back).map(n -> n * per).toArray(),
            perTurn,
            byTurn && !onlyReal ? 1 : 0,
            per,
            transportCost,
            troopCosts);
    // BOMBARDIERI PRESTO: not more ships than the troops can fill, the rest in troops
    final int maxShips = BombardieriPresto.trasportiMassimi(data, player);
    final Coppie pairs =
        wantedPairs.trasporti() <= maxShips
            ? wantedPairs
            : new Coppie(
                maxShips,
                troopCost <= 0
                    ? 0
                    : (int) ((Math.max(0, left) - maxShips * transportCost) / troopCost));
    if (pairs.trasporti() > 0) {
      mandatory.add(
          new ProPurchaseOrders.Mandatory(
              "trasporti", List.of("transport"), pairs.trasporti(), c.casa().get(0)));
    }
    final JsonObject row = new JsonObject();
    row.addProperty("pu", pus);
    row.add("forza_obiettivo", json(wanted));
    row.add("forza_posseduta", json(owned));
    row.addProperty("forza_posseduta_pu", valore(owned, costs));
    row.addProperty("forza_obiettivo_pu", valore(wanted, costs));
    row.add("forza_ordinata", json(byType));
    final JsonObject estimate = threat ? ScortaMinaccia.riga(data, player) : null;
    if (estimate != null) {
      row.add("scorta_minaccia", estimate);
    }
    row.addProperty("forza_ordinata_pu", forcePus);
    row.add("truppe_fabbriche_fuori", abroad);
    row.addProperty("truppe_in_costa", waiting);
    row.addProperty("inglesi_in_attesa", british);
    row.addProperty("guardia_porto", guards);
    row.addProperty("guardia_porto_ordinata", ordered);
    row.add("tipi_truppe", new Gson().toJsonTree(troops));
    row.addProperty("trasporti_in_tempo", near);
    row.addProperty("trasporti_contati", back[back.length - 1]);
    row.add("trasporti_per_turno", new Gson().toJsonTree(back));
    row.addProperty("truppe_a_turno", perTurn);
    row.addProperty("trasporti_ordinati", pairs.trasporti());
    if (early) {
      row.addProperty("bombardieri_ordinati", first.map(m -> m.minimum()).orElse(0));
      row.addProperty("trasporti_senza_tetto", wantedPairs.trasporti());
    }
    row.addProperty("truppe_previste", pairs.truppe());
    synchronized (PENDENTI) {
      PENDENTI.put(player.getName(), row);
    }
    return new ProPurchaseOrders(
        "forza_stabile_usa",
        List.of(new ProPurchaseOrders.Category("truppe", 100, troops)),
        List.copyOf(mandatory),
        c.casa(),
        List.of(),
        c.quotaPiano());
  }

  /** Writes the turn's purchase row on the real game. */
  static void scriviAcquisto(final GameState data, final GamePlayer player) {
    final JsonObject row;
    synchronized (PENDENTI) {
      row = PENDENTI.remove(player.getName());
    }
    if (row != null) {
      IndicazioniP6.registra(
          data,
          player,
          TIPO,
          "FORZA_STABILE_ACQUISTI",
          "solo i pezzi che mancano alla forza, il resto in truppe e trasporti",
          row);
    }
  }

  /** The units owned of each type; tactical bombers count as fighters. */
  static Map<String, Integer> posseduti(
      final GameState data, final GamePlayer player, final Collection<String> types) {
    final Map<String, Integer> out = new LinkedHashMap<>();
    types.forEach(t -> out.put(t, 0));
    for (final Territory t : data.getMap().getTerritories()) {
      for (final Unit u : t.getMatches(Matches.unitIsOwnedBy(player))) {
        final String n = u.getType().getName();
        out.computeIfPresent("tactical_bomber".equals(n) ? "fighter" : n, (k, x) -> x + 1);
      }
    }
    return out;
  }

  /** The own factories outside {@code casa} with what they can produce this turn. */
  static Map<Territory, Integer> fabbricheFuori(
      final GameState data, final GamePlayer player, final Config c) {
    final Map<Territory, Integer> out = new LinkedHashMap<>();
    for (final Territory t : data.getMap().getTerritories()) {
      if (t.isWater()
          || !t.isOwnedBy(player)
          || c.casa().contains(t.getName())
          || !RinforzaTeste.produce(data, player, t)) {
        continue;
      }
      final int n =
          UnitUtils.getProductionPotentialOfTerritory(t.getUnits(), t, player, true, true);
      if (n > 0) {
        out.put(t, n);
      }
    }
    return out;
  }

  /**
   * The troops waiting for a ship: at home and in the land within {@code distanza_casa} of it (the
   * surplus walks to the ports nearby and the shuttle loads it there too).
   */
  static int truppeInCosta(final GameState data, final GamePlayer player, final Config c) {
    return truppeInCosta(data, player, c.casa(), c.distanzaCasa());
  }

  static int truppeInCosta(
      final GameState data, final GamePlayer player, final List<String> casa, final int distance) {
    final Set<Territory> home = new LinkedHashSet<>();
    for (final String name : casa) {
      final Territory t = data.getMap().getTerritoryOrNull(name);
      if (t != null) {
        home.addAll(ReteSbarchi.distanzeTerra(data, t, distance).keySet());
      }
    }
    int n = 0;
    for (final Territory t : home) {
      n +=
          t.getMatches(
                  Matches.unitIsOwnedBy(player)
                      .and(Matches.unitIsLand())
                      .and(Matches.unitIsNotInfrastructure())
                      .and(Matches.unitIsAaForAnything().negate()))
              .size();
    }
    return n;
  }

  /**
   * The empty transports within {@code passi_flotta} sea zones of a home port, by the turn they are
   * back: element {@code k} = those in port within {@code k + 1} turns.
   */
  static int[] trasportiPerTurno(final GameState data, final GamePlayer player, final Config c) {
    return trasportiPerTurno(data, player, c, true);
  }

  /**
   * As above; without {@code portBonus} the ships in a far port do not count one zone more: those
   * of a landing of this turn are often still away the next one (NAVI PER TRUPPE).
   */
  static int[] trasportiPerTurno(
      final GameState data, final GamePlayer player, final Config c, final boolean portBonus) {
    final int[] out = new int[TURNI_RITORNO];
    final Set<Territory> ports = porti(data, c.casa());
    final Map<Territory, Integer> steps =
        new LinkedHashMap<>(
            SbarcoConcentrato.distanze(
                data, ports, c.passiFlotta(), SbarcoConcentrato.libera(player)));
    ports.forEach(z -> steps.put(z, 0));
    for (final Map.Entry<Territory, Integer> z : steps.entrySet()) {
      for (final Unit u :
          z.getKey()
              .getMatches(
                  Matches.unitIsOwnedBy(player)
                      .and(Matches.unitIsSeaTransportButNotCombatSeaTransport())
                      .and(t -> !t.isTransporting()))) {
        final int movement =
            portBonus
                ? Portata.movimento(data, u, z.getKey())
                : u.getUnitAttachment().getMovement(player);
        final int turn = turno(z.getValue(), movement);
        for (int k = turn - 1; k < out.length; k++) {
          out[k]++;
        }
      }
    }
    return out;
  }

  static final int TURNI_RITORNO = 3;

  /** The turns to cover {@code steps} zones (pure), at least 1. */
  static int turno(final int steps, final int movement) {
    return movement <= 0 ? Integer.MAX_VALUE : Math.max(1, (steps + movement - 1) / movement);
  }

  static Set<Territory> porti(final GameState data, final List<String> casa) {
    final Set<Territory> ports = new LinkedHashSet<>();
    for (final String name : casa) {
      final Territory t = data.getMap().getTerritoryOrNull(name);
      if (t != null) {
        ports.addAll(data.getMap().getNeighbors(t, Matches.territoryIsWater()));
      }
    }
    return ports;
  }

  /** The empty transports that reach a home port with the movement of their next turn. */
  static int trasportiVicini(final GameState data, final GamePlayer player, final Config c) {
    return trasportiVicini(data, player, c.casa());
  }

  static int trasportiVicini(
      final GameState data, final GamePlayer player, final List<String> casa) {
    final Set<Territory> ports = porti(data, casa);
    final Map<Territory, Integer> near =
        new LinkedHashMap<>(
            SbarcoConcentrato.distanze(
                data, ports, TrasportiUsa.passiRitorno(), SbarcoConcentrato.libera(player)));
    ports.forEach(z -> near.put(z, 0));
    int n = 0;
    for (final Map.Entry<Territory, Integer> z : near.entrySet()) {
      n +=
          z.getKey()
              .getMatches(
                  Matches.unitIsOwnedBy(player)
                      .and(Matches.unitIsSeaTransportButNotCombatSeaTransport())
                      .and(u -> !u.isTransporting())
                      .and(u -> Portata.movimento(data, u, z.getKey()) >= z.getValue()))
              .size();
    }
    return n;
  }

  // ================================================================================= moves

  // ---------------------------------------------------------------- the home port

  /** The warships the home port needs (0: lever off or no enemy warship near). */
  static int guardiaServe(final GameState data, final GamePlayer player) {
    if (!attiva(data, player)
        || !TrasportiUsa.acceso(data, player, StrategaInterruttori.PORTO_SICURO_USA)) {
      return 0;
    }
    final Config c = Config.get();
    final Set<Territory> near = new LinkedHashSet<>(porti(data, c.casa()));
    near.addAll(
        SbarcoConcentrato.distanze(
                data, porti(data, c.casa()), c.passiMinacciaPorto(), Territory::isWater)
            .keySet());
    final int enemies =
        near.stream()
            .mapToInt(
                z ->
                    z.getMatches(
                            Matches.unitIsSea()
                                .and(Matches.unitIsSeaTransportButNotCombatSeaTransport().negate())
                                .and(u -> player.isAtWar(u.getOwner())))
                        .size())
            .sum();
    return guardia(enemies, c.guardiaMassima());
  }

  /** One warship more than the enemy's, up to {@code max}; none without enemies (pure). */
  static int guardia(final int enemies, final int max) {
    return enemies <= 0 ? 0 : Math.min(max, enemies + 1);
  }

  /** The own warships in the home port that stay as its guard, destroyers first. */
  static List<Unit> guardiaPorto(final GameState data, final GamePlayer player) {
    final int needed = guardiaServe(data, player);
    if (needed == 0) {
      return List.of();
    }
    return porti(data, Config.get().casa()).stream()
        .flatMap(z -> z.getMatches(Matches.unitIsOwnedBy(player).and(Matches.unitIsSea())).stream())
        .filter(Matches.unitIsSeaTransportButNotCombatSeaTransport().negate())
        .filter(u -> ForzaSbarco.copre(u.getUnitAttachment()))
        .filter(u -> !Matches.unitIsCarrier().test(u))
        .sorted(
            Comparator.comparing((Unit u) -> !"destroyer".equals(u.getType().getName()))
                .thenComparing(PER_ID))
        .limit(needed)
        .toList();
  }

  /** The destroyers bought this turn that the home port gets as its guard (switch off: none). */
  static List<Unit> guardieComprate(final GameState data, final GamePlayer player) {
    if (!TrasportiUsa.acceso(data, player, StrategaInterruttori.SPOLA_NAVI_COMPRATE)) {
      return List.of();
    }
    final int missing = guardiaServe(data, player) - guardiaPorto(data, player).size();
    return missing <= 0
        ? List.of()
        : player.getUnitCollection().getUnits().stream()
            .filter(u -> "destroyer".equals(u.getType().getName()))
            .sorted(PER_ID)
            .limit(missing)
            .toList();
  }

  /** The home sea zone where the guards are placed: next to the first home factory. */
  static Set<Territory> portoGuardie(final GameState data) {
    return porti(data, Config.get().casa().subList(0, 1));
  }

  /** An enemy warship is in a home port. */
  static boolean portoOccupato(final GameState data, final GamePlayer player) {
    return porti(data, Config.get().casa()).stream()
        .anyMatch(z -> z.anyUnitsMatch(Matches.unitIsSea().and(u -> player.isAtWar(u.getOwner()))));
  }

  /**
   * The force: own warships that cover the transports and the planes at sea with them. The guards
   * of an occupied home port are not in it: they fight there.
   */
  static List<Unit> forza(final GameState data, final GamePlayer player) {
    final List<Unit> guards =
        guardiaServe(data, player) > 0 && portoOccupato(data, player)
            ? guardiaPorto(data, player)
            : List.of();
    return ForzaSbarco.flotta(data, player).stream()
        .filter(u -> !guards.contains(u))
        .filter(u -> !Matches.unitIsSea().test(u) || ForzaSbarco.copre(u.getUnitAttachment()))
        .toList();
  }

  /** The main convoy (pure): the biggest value, then the name. */
  static Optional<String> principale(final Map<String, Double> value) {
    return value.keySet().stream()
        .min(Comparator.comparingDouble((String z) -> -value.get(z)).thenComparing(z -> z));
  }

  /**
   * Non combat, after the escorts of the landings and of the gathering: the warships not used yet
   * go together to {@code goal}, or as far as they can toward it; then the carriers' free places
   * take the fighters that reach them (the escorts of the bombers only in a {@code threatened}
   * zone, {@link ScortaBombardieri}). Returns the units of the force (Hard leaves them).
   */
  static Set<Unit> segui(
      final GameData data,
      final GamePlayer player,
      final IMoveDelegate del,
      final Territory goal,
      final Set<Unit> held,
      final Set<Territory> threatened,
      final JsonObject row) {
    final Set<Unit> out = new LinkedHashSet<>();
    final List<Unit> there = new ArrayList<>();
    final List<Unit> travelling = new ArrayList<>();
    final Set<Unit> reached = new HashSet<>();
    // the groups that arrive this turn
    for (final List<Unit> g : ScortaSbarco.candidati(data, player, goal, held, Set.of())) {
      reached.addAll(g);
    }
    final List<Unit> arrivals = List.copyOf(reached.stream().sorted(PER_ID).toList());
    final List<Unit> moved = SbarcoConcentrato.muovi(data, player, del, arrivals, goal);
    there.addAll(moved);
    out.addAll(moved);
    // the others: toward it, the planes on a carrier with it
    final Map<Territory, List<Unit>> far = new TreeMap<>(Comparator.comparing(Territory::getName));
    for (final Territory z : data.getMap().getTerritories()) {
      if (!z.isWater() || z.equals(goal)) {
        continue;
      }
      final List<Unit> ships =
          z
              .getMatches(
                  Matches.unitIsOwnedBy(player)
                      .and(Matches.unitIsSea())
                      .and(Matches.unitIsSeaTransportButNotCombatSeaTransport().negate()))
              .stream()
              .filter(u -> !held.contains(u) && !out.contains(u))
              .filter(u -> ForzaSbarco.copre(u.getUnitAttachment()))
              .filter(u -> u.getMovementLeft().intValue() > 0)
              .sorted(Comparator.comparing((Unit u) -> u.getMovementLeft()).thenComparing(PER_ID))
              .toList();
      if (!ships.isEmpty()) {
        far.put(z, ships);
      }
    }
    for (final var e : far.entrySet()) {
      final Optional<Route> r =
          SbarcoConcentrato.rottaVerso(data, player, e.getKey(), goal, e.getValue());
      if (r.isEmpty() || r.get().numberOfSteps() == 0) {
        continue;
      }
      final List<Unit> group = new ArrayList<>(e.getValue());
      group.addAll(aBordo(e.getKey(), player, e.getValue(), held, r.get().numberOfSteps()));
      if (del.performMove(new MoveDescription(group, r.get())).isEmpty()) {
        travelling.addAll(group);
        out.addAll(group);
      }
    }
    final List<Unit> boarded = imbarca(data, player, del, union(held, out), threatened);
    out.addAll(boarded);
    row.addProperty("meta", goal.getName());
    row.add("arrivate", TrasportiProtetti.perTipo(there));
    row.add("in_viaggio", TrasportiProtetti.perTipo(travelling));
    row.add("caccia_imbarcati", TrasportiProtetti.perTipo(boarded));
    return out;
  }

  private static final Comparator<Unit> PER_ID = Comparator.comparing(u -> u.getId().toString());

  private static Set<Unit> union(final Set<Unit> a, final Set<Unit> b) {
    final Set<Unit> out = new HashSet<>(a);
    out.addAll(b);
    return out;
  }

  /** The own planes at sea in {@code z} that the carriers of {@code ships} take along. */
  private static List<Unit> aBordo(
      final Territory z,
      final GamePlayer player,
      final List<Unit> ships,
      final Set<Unit> held,
      final int steps) {
    int room =
        ships.stream()
            .filter(Matches.unitIsCarrier())
            .mapToInt(s -> s.getUnitAttachment().getCarrierCapacity())
            .sum();
    final List<Unit> out = new ArrayList<>();
    for (final Unit p :
        z.getMatches(Matches.unitIsOwnedBy(player).and(Matches.unitIsAir())).stream()
            .filter(u -> !held.contains(u) && u.getMovementLeft().intValue() >= steps)
            .sorted(PER_ID)
            .toList()) {
      final int cost = p.getUnitAttachment().getCarrierCost();
      if (cost > 0 && cost <= room) {
        out.add(p);
        room -= cost;
      }
    }
    return out;
  }

  /** The own fighters on land that reach a free place on an own carrier go there. */
  private static List<Unit> imbarca(
      final GameData data,
      final GamePlayer player,
      final IMoveDelegate del,
      final Set<Unit> busy,
      final Set<Territory> threatened) {
    final List<Unit> out = new ArrayList<>();
    for (final Territory z : data.getMap().getTerritories()) {
      if (!z.isWater()) {
        continue;
      }
      int room = 0;
      for (final Unit u : z.getUnits()) {
        if (u.isOwnedBy(player) && Matches.unitIsCarrier().test(u)) {
          room += u.getUnitAttachment().getCarrierCapacity();
        } else if (Matches.unitIsAir().test(u)) {
          room -= Math.max(0, u.getUnitAttachment().getCarrierCost());
        }
      }
      if (room <= 0) {
        continue;
      }
      for (final Territory from : data.getMap().getTerritories()) {
        if (from.isWater()) {
          continue;
        }
        for (final Unit p :
            from.getMatches(Matches.unitIsOwnedBy(player).and(Matches.unitIsAir())).stream()
                .filter(u -> !busy.contains(u) && !out.contains(u))
                .filter(u -> !AereiSpiaggia.tenuto(data, player, u))
                .filter(u -> threatened.contains(z) || !ScortaBombardieri.tenuto(data, player, u))
                .filter(u -> u.getUnitAttachment().getCarrierCost() > 0)
                .sorted(PER_ID)
                .toList()) {
          final int cost = p.getUnitAttachment().getCarrierCost();
          if (cost > room) {
            continue;
          }
          final Route r =
              data.getMap()
                  .getRouteForUnit(
                      from, z, ProMatches.territoryCanMoveAirUnits(data, player, false), p, player)
                  .orElse(null);
          if (r == null || r.numberOfSteps() > p.getMovementLeft().intValue()) {
            continue;
          }
          if (del.performMove(new MoveDescription(List.of(p), r)).isEmpty()) {
            out.add(p);
            room -= cost;
          }
        }
      }
    }
    return out;
  }

  // ================================================================================ helpers

  static void registra(
      final GameState data,
      final GamePlayer player,
      final String code,
      final String phrase,
      final JsonObject row) {
    IndicazioniP6.registra(data, player, TIPO, code, phrase, row);
  }

  private static int valore(final Map<String, Integer> units, final Map<String, Integer> costs) {
    return units.entrySet().stream()
        .mapToInt(e -> e.getValue() * costs.getOrDefault(e.getKey(), 0))
        .sum();
  }

  private static JsonObject json(final Map<String, Integer> m) {
    final JsonObject o = new JsonObject();
    m.forEach(o::addProperty);
    return o;
  }

  static JsonArray nomi(final Collection<String> names) {
    final JsonArray a = new JsonArray();
    names.stream().sorted().forEach(a::add);
    return a;
  }
}
