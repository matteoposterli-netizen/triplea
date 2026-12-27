package games.strategy.triplea.ai.proplus;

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
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.ProPurchaseOrders;
import games.strategy.triplea.ai.pro.data.ProBattleResult;
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProMatches;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.OriginalOwnerTracker;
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
import java.util.TreeSet;
import javax.annotation.Nullable;

/**
 * SBARCO UK (25/12, Matteo), switch {@code sbarco_uk_r4}, off, in no box, data {@value #RESOURCE}:
 * the UK lands first and alone, one round before the USA can.
 *
 * <ol>
 *   <li>Before the round the UK gets ready at home ({@link SpiaggiaComune}).
 *   <li><b>Combat move</b> ({@link #combattimento}): it lands where it wins and the beach then
 *       holds against the counterattack with the troops and the planes of the allies that move
 *       before the enemy; else it waits. Its own planes only support the attack: a nation cannot
 *       land them where it conquered in the same turn.
 *   <li>The USA wait at sea one turn from the beaches the UK can reach ({@link #spiagge}), so that
 *       they reinforce in the next round ({@link TieniTesta}, {@link AereiSpiaggia}).
 * </ol>
 */
public final class SbarcoUk {
  private SbarcoUk() {}

  public static final String RESOURCE = "proplus/strategia/sbarco-uk.json";
  static final String TIPO = "sbarco_uk";

  record Config(
      int passiMare,
      int unitaMinime,
      double sogliaTenuta,
      double sogliaRischio,
      double sogliaScramble,
      String casa,
      Map<Integer, Turno> acquisti,
      Map<Integer, Turno> acquistiInsieme,
      int truppeSpiaggia,
      Set<String> escluse,
      String nave,
      int trasportiDaCoprire,
      int passiMinacciaLontana,
      int nemiciLontani,
      double sogliaScortati,
      int attesaInsieme,
      double tenutaInsieme) {
    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = SbarcoUk.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          final JsonObject root =
              JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                  .getAsJsonObject();
          final JsonObject p = root.getAsJsonObject("parametri");
          final JsonObject a = root.getAsJsonObject("acquisti");
          cache =
              new Config(
                  (int) v(p, "passi_mare"),
                  (int) v(p, "unita_minime"),
                  v(p, "soglia_tenuta"),
                  v(p, "soglia_rischio"),
                  v(p, "soglia_scramble"),
                  a.get("casa").getAsString(),
                  turni(a.getAsJsonObject("round")),
                  turni(a.getAsJsonObject("round_insieme")),
                  a.get("truppe_spiaggia").getAsInt(),
                  Set.copyOf(strings(root.getAsJsonObject("spiagge_escluse").get("valore"))),
                  root.getAsJsonObject("copertura").get("nave").getAsString(),
                  root.getAsJsonObject("copertura").get("trasporti_da_coprire").getAsInt(),
                  lontano(root, "passi_minaccia").getAsInt(),
                  lontano(root, "nemici_massimi").getAsInt(),
                  lontano(root, "soglia_rischio").getAsDouble(),
                  root.getAsJsonObject("insieme").get("round_di_attesa").getAsInt(),
                  root.getAsJsonObject("insieme").get("soglia_tenuta").getAsDouble());
        } catch (final IOException e) {
          throw new IllegalStateException("File dello sbarco UK non valido: " + e, e);
        }
      }
      return cache;
    }

    private static JsonElement lontano(final JsonObject root, final String key) {
      return root.getAsJsonObject("copertura").getAsJsonObject("lontano").get(key);
    }

    private static Map<Integer, Turno> turni(final JsonObject o) {
      final Map<Integer, Turno> out = new HashMap<>();
      o.entrySet()
          .forEach(
              e -> out.put(Integer.valueOf(e.getKey()), turno(e.getValue().getAsJsonObject())));
      return Map.copyOf(out);
    }

    private static Turno turno(final JsonObject o) {
      final Map<String, Integer> far = new LinkedHashMap<>();
      o.getAsJsonObject("altrove")
          .entrySet()
          .forEach(e -> far.put(e.getKey(), e.getValue().getAsInt()));
      return new Turno(
          o.get("quota").getAsDouble(),
          o.get("trasporti").getAsInt(),
          strings(o.get("truppe")),
          far,
          o.has("porto") ? o.get("porto").getAsString() : null,
          o.get("navi_massime").getAsInt());
    }

    private static List<String> strings(final JsonElement e) {
      final List<String> out = new ArrayList<>();
      e.getAsJsonArray().forEach(x -> out.add(x.getAsString()));
      return List.copyOf(out);
    }

    private static double v(final JsonObject p, final String key) {
      return p.getAsJsonObject(key).get("valore").getAsDouble();
    }
  }

  /**
   * The purchase of a round: the share reserved, the transports near home it gets to, the troops in
   * order, the infantry of the far factories, the overseas port, the most escorts of the ships that
   * wait ({@link CoperturaUk}).
   */
  record Turno(
      double quota,
      int trasporti,
      List<String> truppe,
      Map<String, Integer> altrove,
      @Nullable String porto,
      int naviMassime) {}

  /** The units bought: escorts, transports, troops at home (the list, then again with the rest). */
  record Spesa(int navi, int trasporti, int truppe) {}

  /**
   * The purchase (pure): the {@code cover} escorts, the transports missing, then the round's
   * troops; what is left after the far infantry goes in more troops. A negative cover means that no
   * escort is enough at home: the transports are built in the round's overseas port, or none.
   */
  static Spesa spesa(
      final int pus,
      final int ships,
      final int cover,
      final Turno t,
      final Map<String, Integer> costs) {
    final int shipCost = costs.getOrDefault("transport", 0);
    final int escortCost = costs.getOrDefault(Config.get().nave(), 0);
    final int escorts = escortCost <= 0 ? 0 : Math.max(0, Math.min(cover, pus / escortCost));
    int left = pus - escorts * escortCost;
    int transports = 0;
    while ((cover >= 0 || t.porto() != null)
        && shipCost > 0
        && ships + transports < t.trasporti()
        && left >= shipCost) {
      transports++;
      left -= shipCost;
    }
    final int far =
        t.altrove().values().stream().mapToInt(Integer::intValue).sum()
            * costs.getOrDefault("infantry", 0);
    int troops = 0;
    while (!t.truppe().isEmpty()) {
      final int cost = costs.getOrDefault(t.truppe().get(troops % t.truppe().size()), 0);
      final int kept = troops < t.truppe().size() ? 0 : far;
      if (cost <= 0 || left - kept < cost) {
        break;
      }
      left -= cost;
      troops++;
    }
    return new Spesa(escorts, transports, troops);
  }

  /** The round's purchase of the UK; empty with the switch off or in the other rounds. */
  static Optional<Turno> turno(final GameState data, final GamePlayer player) {
    if (!acceso(data, player)
        || !player.getName().equals(SpiaggiaComune.Config.get().regnoUnito())) {
      return Optional.empty();
    }
    final int round = data.getSequence().getRound();
    final Turno own = Config.get().acquisti().get(round);
    return Optional.ofNullable(
        SbarcoInsieme.attiva(data, player)
            ? Config.get().acquistiInsieme().getOrDefault(round, own)
            : own);
  }

  /**
   * TRASPORTI AL SICURO (27/12, Matteo), switch {@code trasporti_al_sicuro}, off, in no box: the
   * round's overseas port when no port at home holds. The transports are built there or not at all,
   * and its factory is not filled with defenders first. Measured before (280 games): in 165 the
   * transports of round 2 were built at home in a port that does not hold, and in half of them two
   * or more were sunk in the next round.
   */
  static Optional<String> portoSicuro(final GameState data, final GamePlayer player) {
    if (!alSicuro(data, player)
        || CoperturaUk.stato(data, player).filter(s -> !s.regge()).isEmpty()) {
      return Optional.empty();
    }
    return turno(data, player).map(Turno::porto);
  }

  /** TRASPORTI AL SICURO is on for {@code player}, the nation of the landing. */
  static boolean alSicuro(final GameState data, @Nullable final GamePlayer player) {
    return acceso(data, player)
        && player.getName().equals(SpiaggiaComune.Config.get().regnoUnito())
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.TRASPORTI_AL_SICURO);
  }

  /**
   * TRASPORTI AL SICURO: the troops that fill the empty transports next to the overseas port and
   * those bought for it this turn, plus the one that stays; 0 when the lever has nothing to do.
   */
  static int postiLontani(final GameState data, final GamePlayer player) {
    if (!alSicuro(data, player)) {
      return 0;
    }
    final java.util.function.Predicate<games.strategy.engine.data.Unit> ship =
        Matches.unitIsOwnedBy(player).and(Matches.unitIsSeaTransportButNotCombatSeaTransport());
    int empty = 0;
    for (final Territory z : ForzaStabile.porti(data, portiLontani())) {
      empty += (int) z.getMatches(ship).stream().filter(u -> !u.isTransporting(z)).count();
    }
    final boolean safe = portoSicuro(data, player).isPresent();
    // one alone is the map's own transport
    final int ships = (safe || empty > 1 ? empty : 0) + (safe ? player.getMatches(ship).size() : 0);
    return ships == 0 ? 0 : 2 * ships + 1;
  }

  /**
   * TRASPORTI AL SICURO: whether an escort is bought with the transports in {@code port}: enemy
   * warships can reach its waters in two turns, and not more than one escort can face.
   */
  static boolean scortaLontana(final GameState data, final GamePlayer player, final String port) {
    final Config c = Config.get();
    long near = 0;
    for (final Territory z :
        SbarcoConcentrato.distanze(
                data, ForzaStabile.porti(data, List.of(port)), c.passiMinacciaLontana(), t -> true)
            .keySet()) {
      near +=
          z.getMatches(
                  Matches.unitIsSea()
                      .and(Matches.enemyUnit(player))
                      .and(u -> u.getUnitAttachment().getAttack(u.getOwner()) > 0))
              .size();
    }
    return near > 0 && near <= c.nemiciLontani();
  }

  /** The overseas ports of the orders. */
  static List<String> portiLontani() {
    return Config.get().acquisti().values().stream()
        .map(Turno::porto)
        .filter(java.util.Objects::nonNull)
        .distinct()
        .toList();
  }

  /**
   * The orders with the transports only in the {@code safe} port, the rest of the PUs in troops.
   */
  static List<ProPurchaseOrders.Mandatory> soloAlSicuro(
      final List<ProPurchaseOrders.Mandatory> orders,
      final Turno t,
      final String safe,
      final int pus,
      final boolean escort) {
    final List<ProPurchaseOrders.Mandatory> out = new ArrayList<>();
    if (escort && orders.stream().anyMatch(m -> m.unitTypes().equals(List.of("transport")))) {
      out.add(
          new ProPurchaseOrders.Mandatory(
              "scorta_lontana",
              List.of(Config.get().nave()),
              1,
              safe + "|" + ProPurchaseOrders.Mandatory.ONLY));
    }
    for (final ProPurchaseOrders.Mandatory m : orders) {
      if (m.unitTypes().equals(List.of("transport"))) {
        out.add(
            new ProPurchaseOrders.Mandatory(
                m.category(),
                m.unitTypes(),
                m.minimum(),
                safe + "|" + ProPurchaseOrders.Mandatory.ONLY));
      } else if (!m.category().equals("truppe_londra")) {
        out.add(m);
      }
    }
    // as many as the PUs left and the factory allow
    out.add(new ProPurchaseOrders.Mandatory("truppe_londra", t.truppe(), pus, Config.get().casa()));
    return out;
  }

  /** The orders of the round, by factory. */
  static List<ProPurchaseOrders.Mandatory> ordini(
      final Turno t, final Spesa s, final @Nullable String zona) {
    final String home = Config.get().casa();
    // the ships in the port where the others gather
    final String port = zona == null ? home : zona + "|" + home;
    final List<ProPurchaseOrders.Mandatory> out = new ArrayList<>();
    if (s.navi() > 0) {
      out.add(
          new ProPurchaseOrders.Mandatory(
              "scorta_ovest", List.of(Config.get().nave()), s.navi(), port));
    }
    if (s.trasporti() > 0) {
      out.add(
          new ProPurchaseOrders.Mandatory(
              "trasporti_ovest",
              List.of("transport"),
              s.trasporti(),
              // home where the ships gather safely; else the overseas port, never a far factory
              zona != null || t.porto() == null ? port : t.porto() + "|" + home));
    }
    if (s.truppe() > 0) {
      out.add(new ProPurchaseOrders.Mandatory("truppe_londra", t.truppe(), s.truppe(), home));
    }
    t.altrove()
        .forEach(
            (f, n) ->
                out.add(new ProPurchaseOrders.Mandatory("truppe_" + f, List.of("infantry"), n, f)));
    return out;
  }

  /** After the landing: a few troops in the factory of the beach the UK holds. */
  static List<ProPurchaseOrders.Mandatory> allaSpiaggia(
      final GameState data, final GamePlayer player) {
    final List<ProPurchaseOrders.Mandatory> out = new ArrayList<>();
    if (!acceso(data, player)
        || !player.getName().equals(SpiaggiaComune.Config.get().regnoUnito())
        || data.getSequence().getRound() <= round(data, player)) {
      return out;
    }
    for (final Territory t : data.getMap().getTerritories()) {
      if (!t.isWater()
          && t.isOwnedBy(player)
          && ProMatches.territoryHasInfraFactoryAndIsLand().test(t)
          && OriginalOwnerTracker.getOriginalOwner(t).filter(p -> !p.equals(player)).isPresent()) {
        out.add(
            new ProPurchaseOrders.Mandatory(
                "truppe_spiaggia_" + t.getName(),
                List.of("infantry", "artillery", "infantry"),
                Config.get().truppeSpiaggia(),
                t.getName()));
      }
    }
    return out;
  }

  /** The switch is on for the alliance of {@code player}. */
  static boolean acceso(@Nullable final GameState data, @Nullable final GamePlayer player) {
    return data != null
        && player != null
        && (TrasportiUsa.acceso(data, player, StrategaInterruttori.SBARCO_UK_R4)
            // SBARCO INSIEME: the same preparation and purchases, then the UK joins the USA
            || SbarcoInsieme.attiva(data, player));
  }

  /** The round of the landing. */
  static int round(final GameState data, final GamePlayer player) {
    return SbarcoInsieme.attiva(data, player)
        ? SbarcoInsieme.round() - 1
        : SpiaggiaComune.Config.get().round().get(StrategaInterruttori.SBARCO_UK_R4.id());
  }

  /** The round the UK lands in: the USA do not land yet, they gather. */
  static boolean aspettaUsa(final GameState data, final GamePlayer player) {
    return acceso(data, player)
        && player.getName().equals(SpiaggiaComune.Config.get().usa())
        && data.getSequence().getRound() <= round(data, player);
  }

  // ======================================================================== pure rule

  /**
   * A beach: the win of the landing and the Axis' retake (%), the units landed, the ally's units on
   * board that reach it next turn, its value.
   */
  record Spiaggia(
      String territorio, double vittoria, double ripresa, int unita, int rinforzi, double valore) {}

  /**
   * The beach (pure): among those won and held with enough units, first the ones the ally can
   * reinforce next turn, then the highest value, then the safest.
   */
  static Optional<Spiaggia> scegli(
      final Collection<Spiaggia> all, final double sogliaVittoria, final Config c) {
    return all.stream()
        .filter(
            s ->
                s.unita() >= c.unitaMinime()
                    && s.vittoria() >= sogliaVittoria
                    && s.ripresa() <= c.sogliaTenuta()
                    && s.valore() > 0)
        .min(
            Comparator.comparing((Spiaggia s) -> s.rinforzi() < c.unitaMinime())
                .thenComparingDouble(s -> -s.valore())
                .thenComparingDouble(Spiaggia::ripresa)
                .thenComparing(Spiaggia::territorio));
  }

  // ======================================================================== board

  /** The beaches, but for the excluded ones, a transport reaches in a turn from the home ports. */
  static Set<String> spiagge(final GameState data) {
    final GamePlayer uk =
        data.getPlayerList().getPlayerId(SpiaggiaComune.Config.get().regnoUnito());
    final Set<String> out = new TreeSet<>();
    if (uk == null) {
      return out;
    }
    final Set<Territory> zones =
        SbarcoConcentrato.distanze(
                data,
                ForzaStabile.porti(data, QuotaOvestUk.Config.get().casa()),
                Config.get().passiMare(),
                SbarcoConcentrato.libera(uk))
            .keySet();
    for (final Territory z : zones) {
      for (final Territory t : data.getMap().getNeighbors(z, Matches.territoryIsLand())) {
        if (SbarcoConcentrato.bersaglioValido(uk, t)
            && !Config.get().escluse().contains(t.getName())) {
          out.add(t.getName());
        }
      }
    }
    return out;
  }

  /** The USA's units on board that can unload on {@code t} next turn. */
  private static int rinforziUsa(final GameData data, final Territory t) {
    final GamePlayer usa = data.getPlayerList().getPlayerId(SpiaggiaComune.Config.get().usa());
    if (usa == null) {
      return 0;
    }
    final List<Territory> unload =
        data.getMap().getNeighbors(t, Matches.territoryIsWater()).stream()
            .filter(SbarcoConcentrato.libera(usa))
            .toList();
    if (unload.isEmpty()) {
      return 0;
    }
    int out = 0;
    for (final var e :
        SbarcoConcentrato.distanze(
                data, unload, Config.get().passiMare(), SbarcoConcentrato.libera(usa))
            .entrySet()) {
      for (final Unit tr :
          e.getKey()
              .getMatches(
                  Matches.unitIsOwnedBy(usa)
                      .and(Matches.unitIsSeaTransportButNotCombatSeaTransport()))) {
        if (Portata.movimento(data, tr, e.getKey()) >= e.getValue()) {
          out += tr.getTransporting().size();
        }
      }
    }
    return out;
  }

  /** The own planes that reach {@code t} and can come back where they are. */
  private static Map<Unit, Route> appoggio(
      final GameData data, final GamePlayer player, final Territory t) {
    final Map<Unit, Route> out = new LinkedHashMap<>();
    for (final Territory x : data.getMap().getTerritories()) {
      if (x.isWater() || !(x.isOwnedBy(player) || player.isAllied(x.getOwner()))) {
        continue;
      }
      final int straight = data.getMap().getDistance(x, t);
      for (final Unit u : x.getMatches(Matches.unitIsOwnedBy(player).and(Matches.unitIsAir()))) {
        final int moves = u.getMovementLeft().intValue();
        if (straight < 1 || 2 * straight > moves || u.getUnitAttachment().getAttack(player) <= 0) {
          continue;
        }
        data.getMap()
            .getRouteForUnit(
                x, t, ProMatches.territoryCanMoveAirUnits(data, player, true), u, player)
            .filter(r -> 2 * r.numberOfSteps() <= moves)
            .ifPresent(r -> out.put(u, r));
      }
    }
    return out;
  }

  private record Piano(
      Territory t,
      List<PonteRegnoUnito.Viaggio> viaggi,
      Map<Territory, List<Unit>> scorta,
      Map<Unit, Route> aerei) {}

  /** Whether the planes that scramble do not stop the landing in any unload zone. */
  private static boolean passa(
      final ProData proData,
      final ProOddsCalculator calc,
      final List<PonteRegnoUnito.Viaggio> go,
      final Map<Territory, List<Unit>> escort,
      final Set<Unit> busy) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    escort.values().forEach(busy::addAll);
    final Map<Territory, List<Unit>> byZone = new LinkedHashMap<>();
    go.forEach(v -> byZone.computeIfAbsent(v.zona, k -> new ArrayList<>()).add(v.trasporto));
    for (final var e : byZone.entrySet()) {
      final Territory z = e.getKey();
      final List<Unit> planes = SbarcoConcentrato.scrambleNemico(data, player, z);
      if (planes.isEmpty()) {
        continue;
      }
      // every ship that reaches sails with the transports where planes scramble
      final List<Unit> ships = new ArrayList<>(escort.getOrDefault(z, List.of()));
      SbarcoComune.navi(data, player, z, busy).forEach(ships::addAll);
      busy.addAll(ships);
      if (!ships.isEmpty()) {
        escort.put(z, ships);
      }
      final List<Unit> def = new ArrayList<>(e.getValue());
      ships.stream().filter(u -> !def.contains(u)).forEach(def::add);
      if (calc.calculateBattleResults(proData, z, def, planes, List.of()).getWinPercentage()
          < Config.get().sogliaScramble()) {
        return false;
      }
    }
    return true;
  }

  // ======================================================================== combat move

  /**
   * The UK's landing. Returns the units moved (Hard leaves them in its combat move). Empty with the
   * switch off, before the round, once an ally or the UK has landed, or where no beach holds. Never
   * throws.
   */
  static Set<Unit> combattimento(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final SbarcoConcentrato.Stato st) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Set<Unit> moved = new LinkedHashSet<>();
    try {
      if (!acceso(data, player)
          || SbarcoInsieme.attiva(data, player)
          || !SpiaggiaComune.preparaInglesi(data, player)
          || data.getSequence().getRound() < round(data, player)) {
        return moved;
      }
      st.inizio(data.getSequence().getRound());
      final JsonObject row = new JsonObject();
      final JsonArray rows = new JsonArray();
      row.add("spiagge", rows);
      final Map<String, Piano> plans = new HashMap<>();
      final List<Spiaggia> est = new ArrayList<>();
      for (final String name : spiagge(data)) {
        final Territory t = data.getMap().getTerritoryOrNull(name);
        final double value = ReteSbarchi.valoreRaduno(proData, t);
        if (value <= 0) {
          continue;
        }
        final JsonObject o = new JsonObject();
        o.addProperty("territorio", name);
        o.addProperty("valore", AlleatiR5.round1(value));
        rows.add(o);
        stima(proData, calc, t, value, o, plans).ifPresent(est::add);
      }
      final double soglia = IndicazioniP6.Config.get().sogliaVittoria();
      final Optional<Spiaggia> best = scegli(est, soglia, Config.get());
      if (best.isEmpty()) {
        IndicazioniP6.registra(
            data,
            player,
            TIPO,
            "SBARCO_UK_ATTESA",
            "nessuna spiaggia raggiungibile si prende e poi regge: gli inglesi aspettano a casa",
            row);
        return moved;
      }
      esegui(data, player, del, st, best.get(), plans.get(best.get().territorio()), row, moved);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] SBARCO UK: " + e);
    }
    return moved;
  }

  private static Optional<Spiaggia> stima(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final double value,
      final JsonObject o,
      final Map<String, Piano> plans) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Config c = Config.get();
    final Set<GamePlayer> enemies = new LinkedHashSet<>();
    data.getPlayerList().getPlayers().stream().filter(player::isAtWar).forEach(enemies::add);
    final Map<Territory, List<Unit>> escort = new LinkedHashMap<>();
    final Set<Territory> zones =
        new LinkedHashSet<>(data.getMap().getNeighbors(t, Matches.territoryIsWater()));
    final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
    final Set<Territory> cleared = new LinkedHashSet<>(zones);
    cleared.removeIf(SbarcoConcentrato.libera(player).negate());
    tm.populateEnemyAttackOptionsOfEveryEnemy(cleared, zones);
    final Set<Unit> busy = new HashSet<>();
    final List<PonteRegnoUnito.Viaggio> go =
        SbarcoComune.viaggi(proData, calc, tm, enemies, t, o, escort, busy, c.sogliaRischio());
    if (go == null || go.isEmpty()) {
      o.addProperty("stato", go == null ? "non_raggiunta" : "trasporti_esposti");
      return Optional.empty();
    }
    final List<Unit> cargo = new ArrayList<>();
    go.forEach(v -> cargo.addAll(v.carico));
    o.addProperty("unita", cargo.size());
    if (cargo.size() < c.unitaMinime()) {
      o.addProperty("stato", "poche_truppe");
      return Optional.empty();
    }
    if (!passa(proData, calc, go, escort, busy)) {
      o.addProperty("stato", "intercettato");
      return Optional.empty();
    }
    final List<Unit> defenders = t.getMatches(Matches.enemyUnit(player));
    double win = 100;
    List<Unit> left = cargo;
    Map<Unit, Route> planes = Map.of();
    if (defenders.stream().anyMatch(Matches.unitIsNotInfrastructure())) {
      planes = appoggio(data, player, t);
      final List<Unit> att = new ArrayList<>(cargo);
      att.addAll(planes.keySet());
      final ProBattleResult r = calc.calculateBattleResults(proData, t, att, defenders, List.of());
      win = r.getWinPercentage();
      left = r.getAverageAttackersRemaining().stream().filter(Matches.unitIsLand()).toList();
    }
    o.addProperty("difensori", defenders.size());
    o.addProperty("aerei_in_appoggio", planes.size());
    o.addProperty("vittoria_pct", AlleatiR5.round1(win));
    o.addProperty("superstiti", left.size());
    final List<Unit> hold = new ArrayList<>(left);
    // the allies that move before the enemy: never the own planes nor those of the USA
    final List<Unit> allied = AereiSpiaggia.previsti(proData, calc, t);
    hold.addAll(allied);
    o.add("aerei_alleati", TrasportiProtetti.perTipo(allied));
    final double back =
        left.isEmpty() ? 100 : PonteConcentrato.contrattacco(proData, calc, t, hold, enemies, o)[1];
    final int next = rinforziUsa(data, t);
    o.addProperty("ripresa_asse_pct", AlleatiR5.round1(back));
    o.addProperty("usa_a_bordo_in_portata", next);
    o.addProperty("stato", back <= c.sogliaTenuta() ? "regge" : "non_regge");
    plans.put(t.getName(), new Piano(t, go, escort, planes));
    return Optional.of(new Spiaggia(t.getName(), win, back, cargo.size(), next, value));
  }

  private static void esegui(
      final GameData data,
      final GamePlayer player,
      final IMoveDelegate del,
      final SbarcoConcentrato.Stato st,
      final Spiaggia s,
      final Piano p,
      final JsonObject row,
      final Set<Unit> moved) {
    // the escort first: it meets the planes that scramble
    p.scorta().forEach((z, us) -> moved.addAll(SbarcoConcentrato.muovi(data, player, del, us, z)));
    int landed = 0;
    final List<String> ids = new ArrayList<>();
    final List<Unit> ashore = new ArrayList<>();
    final Map<String, String> zones = new LinkedHashMap<>();
    for (final PonteRegnoUnito.Viaggio v : p.viaggi()) {
      final int n = PonteRegnoUnito.esegui(del, v, p.t());
      moved.add(v.trasporto);
      moved.addAll(v.carico);
      if (n > 0) {
        landed += n;
        ashore.addAll(v.carico);
        ids.add(v.trasporto.getId().toString());
        zones.put(v.trasporto.getId().toString(), v.zona.getName());
      }
    }
    int planes = 0;
    if (landed > 0) {
      for (final var e : p.aerei().entrySet()) {
        final Optional<String> err =
            del.performMove(new MoveDescription(List.of(e.getKey()), e.getValue()));
        if (err.isEmpty()) {
          planes++;
          moved.add(e.getKey());
        } else {
          ProLogger.warn("[Pro+] SBARCO UK, aereo: " + err.get());
        }
      }
    }
    row.addProperty("bersaglio", s.territorio());
    row.addProperty("vittoria_pct", AlleatiR5.round1(s.vittoria()));
    row.addProperty("ripresa_asse_pct", AlleatiR5.round1(s.ripresa()));
    row.addProperty("rinforzi_usa_a_bordo", s.rinforzi());
    row.addProperty("unita_previste", s.unita());
    row.addProperty("unita_sbarcate", landed);
    row.addProperty("aerei_in_appoggio", planes);
    IndicazioniP6.registra(
        data,
        player,
        TIPO,
        "SBARCO_UK_ESEGUITO",
        "gli inglesi sbarcano per primi dove la spiaggia regge il contrattacco",
        row);
    if (landed == 0) {
      return;
    }
    // the same row as the other landings: the allies, the escort and the measures read it
    final JsonObject land = new JsonObject();
    land.addProperty("bersaglio", s.territorio());
    land.addProperty("perche", "sbarco_uk");
    land.addProperty("vittoria_pct", AlleatiR5.round1(s.vittoria()));
    land.addProperty("valore", AlleatiR5.round1(s.valore()));
    land.addProperty("trasporti", ids.size());
    land.addProperty("unita_previste", s.unita());
    land.addProperty("unita_sbarcate", landed);
    land.add("sbarcate", TrasportiProtetti.perTipo(ashore));
    final JsonObject z = new JsonObject();
    zones.values().forEach(n -> z.addProperty(n, z.has(n) ? z.get(n).getAsInt() + 1 : 1));
    land.add("zone_di_scarico", z);
    final String code = SbarcoConcentrato.Decisione.SBARCO_IN_FORZA.name();
    IndicazioniP6.registra(
        data, player, SbarcoConcentrato.TIPO, code, "sbarco inglese prima degli USA", land);
    final SbarcoConcentrato.Sbarco sb =
        new SbarcoConcentrato.Sbarco(
            code, s.territorio(), List.copyOf(ids), zones, landed, st.round, land);
    sb.sbarcate = landed;
    st.sbarchi.add(sb);
  }
}
