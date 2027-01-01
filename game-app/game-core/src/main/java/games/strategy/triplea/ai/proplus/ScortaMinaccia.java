package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.delegate.Matches;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import javax.annotation.Nullable;

/**
 * SCORTA SULLA MINACCIA (26/12, Matteo), switch {@code scorta_minaccia_usa}, off, in no box, data
 * {@value #RESOURCE}; only with {@link ForzaStabile} on. The minimum is a number of planes and PUs
 * of warships whose types are drawn at random (with room on the carriers for the planes that land
 * there); above it, each turn, the cheapest ships and planes with which the convoys hold the attack
 * the enemy can make now, without a cap in PUs. What they save goes in troops and transports. With
 * the same switch:
 *
 * <ul>
 *   <li>a bridgehead that holds with the troops the ally can land right after is fed, not left
 *       ({@link TieniTesta});
 *   <li>the fighters on the carriers land on a bridgehead that holds with them, if the ships hold
 *       without them ({@link AereiSpiaggia}).
 * </ul>
 */
final class ScortaMinaccia {
  private ScortaMinaccia() {}

  static final String RESOURCE = "proplus/strategia/scorta-minaccia.json";

  /** {@code pezzi}: what can be bought together, with how many times at most. */
  record Config(
      List<Pezzo> pezzi,
      double soglia,
      Map<String, Integer> aereiMare,
      Map<String, Integer> aereiTerra,
      int terraTurno,
      int puTurno,
      int dalRound,
      Map<String, Integer> aereiPrima,
      int puNaviPrima,
      int puNavi,
      Map<String, Integer> navi,
      int incursione,
      double fattoreValore) {
    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = ScortaMinaccia.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          final JsonObject p =
              JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                  .getAsJsonObject()
                  .getAsJsonObject("parametri");
          final List<Pezzo> pieces = new ArrayList<>();
          for (final JsonElement e : p.getAsJsonObject("pezzi").getAsJsonArray("valore")) {
            final List<String> types = new ArrayList<>();
            e.getAsJsonObject().getAsJsonArray("tipi").forEach(x -> types.add(x.getAsString()));
            pieces.add(
                new Pezzo(List.copyOf(types), e.getAsJsonObject().get("massimo").getAsInt()));
          }
          cache =
              new Config(
                  List.copyOf(pieces),
                  p.getAsJsonObject("soglia_rischio").get("valore").getAsDouble(),
                  numeri(p, "aerei_mare"),
                  numeri(p, "aerei_terra"),
                  p.getAsJsonObject("aerei_terra_turno").get("valore").getAsInt(),
                  p.getAsJsonObject("pu_turno").get("valore").getAsInt(),
                  p.getAsJsonObject("quota_dal_round").get("valore").getAsInt(),
                  numeri(p, "aerei_mare_prima"),
                  p.getAsJsonObject("pu_navi_prima").get("valore").getAsInt(),
                  p.getAsJsonObject("pu_navi_minimi").get("valore").getAsInt(),
                  numeri(p, "navi_minime"),
                  p.getAsJsonObject("incursione").get("valore").getAsInt(),
                  p.getAsJsonObject("fattore_valore").get("valore").getAsDouble());
        } catch (final IOException e) {
          throw new IllegalStateException("File della scorta non valido: " + e, e);
        }
      }
      return cache;
    }

    /** The minimum of a round: the landing first, the whole quota from {@code dalRound}. */
    Config nel(final int round) {
      return round >= dalRound
          ? this
          : new Config(
              pezzi,
              soglia,
              aereiPrima,
              Map.of(),
              0,
              puTurno,
              dalRound,
              aereiPrima,
              puNaviPrima,
              puNaviPrima,
              navi,
              incursione,
              fattoreValore);
    }
  }

  private static Map<String, Integer> numeri(final JsonObject p, final String key) {
    final Map<String, Integer> out = new java.util.TreeMap<>();
    p.getAsJsonObject(key)
        .getAsJsonObject("valore")
        .entrySet()
        .forEach(e -> out.put(e.getKey(), e.getValue().getAsInt()));
    return java.util.Collections.unmodifiableMap(out);
  }

  record Pezzo(List<String> tipi, int massimo) {}

  /** What the start of the turn shows, before the purchase is planned after a simulated turn. */
  private record Stato(
      int round, List<String> minimo, Map<String, Integer> extra, JsonObject riga) {}

  private static final Map<String, Stato> INIZIO = new HashMap<>();

  static boolean attiva(@Nullable final GameState data, @Nullable final GamePlayer player) {
    return ForzaStabile.attiva(data, player)
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.SCORTA_MINACCIA_USA);
  }

  static boolean proporzionata(final GameState data, final GamePlayer player) {
    return attiva(data, player)
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.SCORTA_PROPORZIONATA);
  }

  /**
   * SCORTA PROPORZIONATA (pure): new ships are worth buying only while the whole force, owned plus
   * bought, costs at most {@code factor} times all the transports and troops at sea. Until 1/1 the
   * limit was of each point by itself: the points of few empty transports were refused the ships
   * that escort the full convoy the turns after (200 games: 49 PUs lost at sea instead of 39).
   */
  static boolean conviene(
      final int owned, final double bought, final int value, final double factor) {
    return owned + bought <= factor * value;
  }

  /**
   * The units missing to the minimum (pure): a carrier while its planes have no room, those planes,
   * then warships drawn by weight until their PUs are reached.
   */
  static List<String> mancanti(
      final Map<String, Integer> owned,
      final Map<String, Integer> costs,
      final int room,
      final Config c,
      final Random random) {
    final List<String> planes = new ArrayList<>();
    c.aereiMare().forEach((t, n) -> planes.addAll(nCopie(n - owned.getOrDefault(t, 0), t)));
    final int wantedPlaces = c.aereiMare().values().stream().mapToInt(n -> n).sum();
    final List<String> out = new ArrayList<>();
    int pus = 0;
    for (final String t : c.navi().keySet()) {
      pus += owned.getOrDefault(t, 0) * costs.getOrDefault(t, 0);
    }
    for (int places = owned.getOrDefault("carrier", 0) * room;
        room > 0 && places < wantedPlaces && costs.getOrDefault("carrier", 0) > 0;
        places += room) {
      out.add("carrier");
      if (!planes.isEmpty()) {
        out.add(planes.remove(0));
      }
      pus += costs.get("carrier");
    }
    out.addAll(planes);
    final List<String> bag = new ArrayList<>();
    c.navi()
        .forEach(
            (t, weight) -> {
              if (costs.getOrDefault(t, 0) > 0) {
                bag.addAll(java.util.Collections.nCopies(weight, t));
              }
            });
    while (pus < c.puNavi() && !bag.isEmpty()) {
      final String t = bag.get(random.nextInt(bag.size()));
      out.add(t);
      pus += costs.get(t);
    }
    return out;
  }

  private static List<String> nCopie(final int n, final String t) {
    return java.util.Collections.nCopies(Math.max(0, n), t);
  }

  /**
   * The planes based on land (bombers) missing to the minimum, a few a turn within {@code pus}:
   * they do not cover the ships, so they come after the escort (pure).
   */
  static List<String> terra(
      final Map<String, Integer> owned,
      final Map<String, Integer> costs,
      final Config c,
      final int pus) {
    final List<String> out = new ArrayList<>();
    int left = pus;
    for (final var e : c.aereiTerra().entrySet()) {
      final int cost = costs.getOrDefault(e.getKey(), 0);
      for (int n = owned.getOrDefault(e.getKey(), 0);
          n < e.getValue() && out.size() < c.terraTurno() && cost > 0 && cost <= left;
          n++) {
        out.add(e.getKey());
        left -= cost;
      }
    }
    return out;
  }

  /** The own units of each type on the map (each type by itself). */
  static Map<String, Integer> posseduti(final GameState data, final GamePlayer player) {
    final Map<String, Integer> out = new HashMap<>();
    for (final Territory t : data.getMap().getTerritories()) {
      for (final Unit u : t.getMatches(Matches.unitIsOwnedBy(player))) {
        out.merge(u.getType().getName(), 1, Integer::sum);
      }
    }
    return out;
  }

  /** The first units of {@code missing} within {@code max} PUs, the first one always (pure). */
  static List<String> entro(
      final List<String> missing, final Map<String, Integer> costs, final int max) {
    final List<String> out = new ArrayList<>();
    int spent = 0;
    for (final String t : missing) {
      final int cost = costs.getOrDefault(t, 0);
      if (out.isEmpty() || spent + cost <= max) {
        out.add(t);
        spent += cost;
      }
    }
    return out;
  }

  private static List<String> mancanti(
      final GameState data, final GamePlayer player, final Map<String, Integer> costs) {
    final int room =
        data.getUnitTypeList()
            .getUnitTypeOrThrow("carrier")
            .getUnitAttachment()
            .getCarrierCapacity();
    return mancanti(
        posseduti(data, player),
        costs,
        room,
        Config.get().nel(data.getSequence().getRound()),
        new Random());
  }

  /** The units missing to the minimum, drawn once a turn on the real game. */
  static List<String> minimo(
      final GameState data, final GamePlayer player, final Map<String, Integer> costs) {
    synchronized (INIZIO) {
      final Stato s = INIZIO.get(player.getName());
      if (s != null && s.round() == data.getSequence().getRound()) {
        return s.minimo();
      }
    }
    return mancanti(data, player, costs);
  }

  /** The units to buy above the minimum this turn; empty with the switch off or no threat. */
  static Map<String, Integer> extra(final GameState data, final GamePlayer player) {
    synchronized (INIZIO) {
      final Stato s = INIZIO.get(player.getName());
      return s == null || s.round() != data.getSequence().getRound() ? Map.of() : s.extra();
    }
  }

  /** The turn's estimate for the register, {@code null} without one. */
  static @Nullable JsonObject riga(final GameState data, final GamePlayer player) {
    synchronized (INIZIO) {
      final Stato s = INIZIO.get(player.getName());
      return s == null || s.round() != data.getSequence().getRound() ? null : s.riga().deepCopy();
    }
  }

  /**
   * Before the purchase, on the real game: the points to cover are the sea zones with transports
   * (landing, way back, home), the loaded ones where the next convoy gathers. The most valuable
   * first, each gets the smallest escort that holds from the ships no other point has; what is
   * missing is bought, so the need is the sum of the points. A point that nothing covers asks for
   * nothing. Never throws.
   */
  static void prepara(
      final ProData proData, final ProOddsCalculator calc, final String lastGathering) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    synchronized (INIZIO) {
      INIZIO.remove(player.getName());
    }
    if (!attiva(data, player)) {
      return;
    }
    try {
      final Map<String, Integer> costs = Impegno.costiAcquisto(data, player);
      final List<String> minimum = List.copyOf(mancanti(data, player, costs));
      synchronized (INIZIO) {
        INIZIO.put(
            player.getName(),
            new Stato(data.getSequence().getRound(), minimum, Map.of(), new JsonObject()));
      }
      final List<Unit> transports = ForzaSbarco.trasporti(data, player);
      final List<Unit> loaded = transports.stream().filter(Unit::isTransporting).toList();
      final Map<Territory, List<Unit>> convoys = new LinkedHashMap<>();
      for (final Territory z : data.getMap().getTerritories()) {
        if (z.isWater()) {
          final List<Unit> here = transports.stream().filter(z.getUnits()::contains).toList();
          if (!here.isEmpty()) {
            convoys.put(z, here);
          }
        }
      }
      final Territory base = data.getMap().getTerritoryOrNull(lastGathering);
      if (base != null && base.isWater() && !loaded.isEmpty()) {
        // the loaded transports count once, where the next convoy gathers
        convoys.replaceAll((z, l) -> l.stream().filter(u -> !loaded.contains(u)).toList());
        convoys.values().removeIf(List::isEmpty);
        final List<Unit> there = new ArrayList<>(convoys.getOrDefault(base, List.of()));
        there.addAll(loaded);
        convoys.put(base, there);
      }
      if (convoys.isEmpty()) {
        return;
      }
      final Set<GamePlayer> enemies = new LinkedHashSet<>();
      data.getPlayerList().getPlayers().stream().filter(player::isAtWar).forEach(enemies::add);
      final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
      tm.populateEnemyAttackOptionsOfEveryEnemy(convoys.keySet(), convoys.keySet());

      // the force with the pieces of the minimum that are ordered anyway
      final List<Unit> force = new ArrayList<>(ForzaStabile.forza(data, player));
      // the planes on land can go back to the carriers
      for (final Territory t : data.getMap().getTerritories()) {
        if (!t.isWater()) {
          t.getMatches(Matches.unitIsOwnedBy(player).and(Matches.unitIsAir())).stream()
              .filter(u -> AereiSpiaggia.Config.get().tipi().contains(u.getType().getName()))
              .forEach(force::add);
        }
      }
      minimum.forEach(t -> force.addAll(nuove(data, player, t, 1)));
      final List<Territory> order =
          convoys.keySet().stream()
              .sorted(
                  Comparator.comparingInt((Territory z) -> -valore(convoys.get(z), costs))
                      .thenComparing(Territory::getName))
              .toList();
      // each ship and plane covers one point only: what the first ones leave goes to the next
      final List<Unit> free = new ArrayList<>(force);
      final JsonObject zones = new JsonObject();
      final Map<String, Integer> extra = new LinkedHashMap<>();
      double spent = 0;
      // SCORTA PROPORZIONATA: an enemy unit attacks one point a turn, so it asks for new ships once
      final boolean capped = proporzionata(data, player);
      final Set<Unit> counted = new LinkedHashSet<>();
      final int fleet =
          force.stream().mapToInt(u -> costs.getOrDefault(u.getType().getName(), 0)).sum();
      final int atSea = convoys.values().stream().mapToInt(l -> valore(l, costs)).sum();
      for (final Territory z : order) {
        final List<Unit> all0 = ForzaSbarco.minaccia(tm, z, enemies);
        final List<Unit> att = all0.stream().filter(u -> !counted.contains(u)).toList();
        final Set<Unit> def = new LinkedHashSet<>(convoys.get(z));
        z
            .getMatches(
                Matches.isUnitAllied(player).and(Matches.unitIsSea().or(Matches.unitIsAir())))
            .stream()
            .filter(u -> !u.isOwnedBy(player))
            .filter(
                u ->
                    !Matches.unitIsSea().test(u)
                        || Matches.unitIsSeaTransportButNotCombatSeaTransport().test(u)
                        || ForzaSbarco.copre(u.getUnitAttachment()))
            .forEach(def::add);
        final List<List<Unit>> groups = new ArrayList<>();
        final List<Double> prices = new ArrayList<>();
        for (final List<Unit> g : gruppi(free)) {
          groups.add(g);
          prices.add(
              g.stream().mapToInt(u -> costs.getOrDefault(u.getType().getName(), 1)).sum()
                  * COSTO_POSSEDUTA);
        }
        final int owned = groups.size();
        for (final Pezzo p : Config.get().pezzi()) {
          for (int i = 0; i < p.massimo(); i++) {
            final List<Unit> units = new ArrayList<>();
            p.tipi().forEach(t -> units.addAll(nuove(data, player, t, 1)));
            groups.add(units);
            prices.add(p.tipi().stream().mapToDouble(t -> costs.getOrDefault(t, 0)).sum());
          }
        }
        // the same units by type give the same estimate
        final Map<List<String>, Double> known = new HashMap<>();
        final ScortaSbarco.Scelta s =
            ScortaSbarco.scortaMinima(
                prices,
                idx -> {
                  final List<Unit> all = new ArrayList<>(def);
                  idx.forEach(i -> all.addAll(groups.get(i)));
                  return known.computeIfAbsent(
                      all.stream().map(u -> u.getType().getName()).sorted().toList(),
                      k -> ForzaSbarco.vittoria(proData, calc, z, att, all));
                },
                Config.get().soglia());
        double cost = 0;
        final List<Unit> escort = new ArrayList<>();
        final List<Unit> bought = new ArrayList<>();
        for (final int i : s.scelti()) {
          if (i < owned) {
            escort.addAll(groups.get(i));
          } else {
            bought.addAll(groups.get(i));
            cost += prices.get(i);
          }
        }
        free.removeAll(escort);
        final int protectedValue = valore(convoys.get(z), costs);
        final int escortValue =
            escort.stream().mapToInt(u -> costs.getOrDefault(u.getType().getName(), 0)).sum();
        final double asked = cost;
        if (capped && cost > 0) {
          if (conviene(fleet, spent + cost, atSea, Config.get().fattoreValore())) {
            counted.addAll(att);
          } else {
            bought.clear();
            cost = 0;
          }
        }
        bought.forEach(u -> extra.merge(u.getType().getName(), 1, Integer::sum));
        spent += cost;
        final JsonObject o = new JsonObject();
        o.addProperty("trasporti", convoys.get(z).size());
        o.add("minaccia", TrasportiProtetti.perTipo(att));
        o.addProperty("vittoria_nemica_senza_scorta", AlleatiR5.round1(s.prima()));
        o.addProperty("vittoria_nemica_con_la_scorta", AlleatiR5.round1(s.dopo()));
        o.addProperty("copribile", s.basta());
        o.add("scorta_dalla_forza", TrasportiProtetti.perTipo(escort));
        o.add("scorta_da_comprare", TrasportiProtetti.perTipo(bought));
        o.addProperty("pu_necessari", cost);
        if (capped) {
          o.addProperty("valore_protetto", protectedValue);
          o.addProperty("scorta_posseduta_pu", escortValue);
          o.addProperty("pu_chiesti", asked);
          o.addProperty("forza_totale_pu", fleet);
          o.addProperty("valore_in_mare", atSea);
          o.addProperty("nemici_gia_contati", all0.size() - att.size());
        }
        zones.add(z.getName(), o);
      }
      final JsonObject row = new JsonObject();
      row.add("zone", zones);
      row.addProperty("pu_sopra_il_minimo", spent);
      synchronized (INIZIO) {
        INIZIO.put(
            player.getName(),
            new Stato(data.getSequence().getRound(), minimum, Map.copyOf(extra), row));
      }
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] SCORTA MINACCIA: " + e);
    }
  }

  /**
   * The force as it can be split: each warship by itself, a carrier with the planes that fit on it;
   * the planes without a place cannot stay at sea and are left out.
   */
  static List<List<Unit>> gruppi(final List<Unit> force) {
    final List<Unit> planes = new ArrayList<>(force.stream().filter(Matches.unitIsAir()).toList());
    final List<List<Unit>> out = new ArrayList<>();
    for (final Unit s : force) {
      if (!Matches.unitIsSea().test(s)) {
        continue;
      }
      final List<Unit> group = new ArrayList<>(List.of(s));
      int room = Matches.unitIsCarrier().test(s) ? s.getUnitAttachment().getCarrierCapacity() : 0;
      for (final java.util.Iterator<Unit> it = planes.iterator(); it.hasNext(); ) {
        final Unit p = it.next();
        final int cost = p.getUnitAttachment().getCarrierCost();
        if (cost > 0 && cost <= room) {
          group.add(p);
          room -= cost;
          it.remove();
        }
      }
      out.add(group);
    }
    return out;
  }

  /**
   * The raid a point must hold at least: the {@code max} most valuable units of the attack that can
   * fight at sea, planes first since they come from anywhere (pure).
   */
  static List<Unit> incursione(
      final List<Unit> attack, final java.util.function.ToIntFunction<Unit> value, final int max) {
    return attack.stream()
        .filter(Matches.unitIsNotLand())
        .filter(Matches.unitIsSeaTransportButNotCombatSeaTransport().negate())
        .sorted(
            Comparator.comparing((Unit u) -> !Matches.unitIsAir().test(u))
                .thenComparing(Comparator.comparingInt(value).reversed())
                .thenComparing(u -> u.getId().toString()))
        .limit(max)
        .toList();
  }

  /** An own unit is taken before a new one that does as much. */
  private static final double COSTO_POSSEDUTA = 0.01;

  /** What the transports and their troops cost. */
  private static int valore(final List<Unit> transports, final Map<String, Integer> costs) {
    int v = 0;
    for (final Unit tr : transports) {
      v += costs.getOrDefault(tr.getType().getName(), 0);
      for (final Unit u : tr.getTransporting()) {
        v += costs.getOrDefault(u.getType().getName(), 0);
      }
    }
    return v;
  }

  private static List<Unit> nuove(
      final GameData data, final GamePlayer player, final String type, final int n) {
    return n <= 0
        ? List.of()
        : data.getUnitTypeList().getUnitTypeOrThrow(type).createTemp(n, player);
  }

  /**
   * The fighters on the own carriers the ships can do without: in each sea zone the fewest stay
   * with which the enemy does not win there. Empty with the switch off.
   */
  static Set<Unit> cacciaLiberi(final ProData proData, final ProOddsCalculator calc) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Set<Unit> out = new LinkedHashSet<>();
    if (!attiva(data, player)) {
      return out;
    }
    final Map<Territory, List<Unit>> planes = new LinkedHashMap<>();
    for (final Territory z : data.getMap().getTerritories()) {
      if (z.isWater()) {
        final List<Unit> here =
            z
                .getMatches(
                    Matches.unitIsOwnedBy(player)
                        .and(Matches.unitIsAir())
                        .and(
                            u -> AereiSpiaggia.Config.get().tipi().contains(u.getType().getName())))
                .stream()
                .sorted(Comparator.comparing(u -> u.getId().toString()))
                .toList();
        if (!here.isEmpty()) {
          planes.put(z, here);
        }
      }
    }
    if (planes.isEmpty()) {
      return out;
    }
    final Set<GamePlayer> enemies = new LinkedHashSet<>();
    data.getPlayerList().getPlayers().stream().filter(player::isAtWar).forEach(enemies::add);
    final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
    tm.populateEnemyAttackOptionsOfEveryEnemy(planes.keySet(), planes.keySet());
    for (final var e : planes.entrySet()) {
      final Territory z = e.getKey();
      final List<Unit> here = e.getValue();
      final List<Unit> att = ForzaSbarco.minaccia(tm, z, enemies);
      final List<Unit> others =
          z
              .getMatches(
                  Matches.isUnitAllied(player).and(Matches.unitIsSea().or(Matches.unitIsAir())))
              .stream()
              .filter(u -> !here.contains(u))
              .toList();
      final int stay =
          TieniTesta.minimo(
              here.size(),
              n -> {
                final List<Unit> def = new ArrayList<>(others);
                def.addAll(here.subList(0, n));
                return ForzaSbarco.vittoria(proData, calc, z, att, def);
              },
              Config.get().soglia());
      if (stay >= 0) {
        out.addAll(here.subList(stay, here.size()));
      }
    }
    return out;
  }
}
