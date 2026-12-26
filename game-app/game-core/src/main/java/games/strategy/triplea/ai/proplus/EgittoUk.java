package games.strategy.triplea.ai.proplus;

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
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProMatches;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.annotation.Nullable;

/**
 * EGITTO UK (25/12, Matteo), switch {@code egitto_uk}, off, in no box, data {@value #RESOURCE}: the
 * UK gathers the troops near its African base in the first rounds, builds a factory there in the
 * first turn and then produces infantry in it every turn until the base is safe.
 */
public final class EgittoUk {
  private EgittoUk() {}

  public static final String RESOURCE = "proplus/strategia/egitto-uk.json";
  static final String TIPO = "egitto_uk";

  /** The factory rows of the turn (the purchase may be planned on a copy of the game). */
  private static final Map<String, JsonObject> PENDENTI = new HashMap<>();

  /** The land troops around the base at the start of the turn, before Hard's simulated moves. */
  private record Truppe(int round, List<Unit> proprie, List<Unit> nemiche) {}

  private static final Map<String, Truppe> INIZIO = new HashMap<>();

  /** The round in which the base was seen safe at the start of the turn, by player. */
  private static final Map<String, Integer> SICURA = new HashMap<>();

  /** The garrison of the base with a factory, by player, for the round it was computed in. */
  private static final Map<String, Truppe> GUARNIGIONE = new HashMap<>();

  /** EGITTO LEGGERO: the troops the threat asks for in a round, by player. */
  private record Leggero(int round, int unita) {}

  private static final Map<String, Leggero> LEGGERO = new HashMap<>();

  record Config(
      String nazione,
      String base,
      int roundRiunione,
      int roundFabbrica,
      double sogliaFabbrica,
      int roundAcquisti,
      int unitaTurno,
      List<String> truppe,
      double sogliaGuarnigione,
      int passiSicurezza,
      int leggeroFinoRound) {
    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = EgittoUk.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          final JsonObject o =
              JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                  .getAsJsonObject();
          final JsonObject p = o.getAsJsonObject("parametri");
          final List<String> troops = new ArrayList<>();
          p.getAsJsonObject("truppe")
              .getAsJsonArray("valore")
              .forEach(x -> troops.add(x.getAsString()));
          cache =
              new Config(
                  o.getAsJsonObject("nazione").get("valore").getAsString(),
                  o.getAsJsonObject("base").get("valore").getAsString(),
                  (int) v(p, "round_riunione"),
                  (int) v(p, "round_fabbrica"),
                  v(p, "soglia_fabbrica"),
                  (int) v(p, "round_acquisti"),
                  (int) v(p, "unita_turno"),
                  List.copyOf(troops),
                  v(p, "soglia_guarnigione"),
                  (int) v(p, "passi_sicurezza"),
                  (int) v(p, "leggero_fino_round"));
        } catch (final IOException e) {
          throw new IllegalStateException("File della base inglese non valido: " + e, e);
        }
      }
      return cache;
    }

    private static double v(final JsonObject p, final String key) {
      return p.getAsJsonObject(key).get("valore").getAsDouble();
    }
  }

  static boolean attiva(@Nullable final GameState data, @Nullable final GamePlayer player) {
    return data != null
        && player != null
        && player.getName().equals(Config.get().nazione())
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.EGITTO_UK);
  }

  /** The base, if {@code player} owns it. */
  private static Optional<Territory> base(final GameState data, final GamePlayer player) {
    return Optional.ofNullable(data.getMap().getTerritoryOrNull(Config.get().base()))
        .filter(t -> t.isOwnedBy(player));
  }

  private static boolean fabbrica(final Territory t) {
    return ProMatches.territoryHasInfraFactoryAndIsLand().test(t);
  }

  // ======================================================================== the troops near

  /** The own land units one step from the base that can move, with their territory. */
  private static Map<Unit, Territory> vicine(
      final GameState data, final GamePlayer player, final Territory base) {
    final Map<Unit, Territory> out = new LinkedHashMap<>();
    data.getMap().getNeighbors(base, Matches.territoryIsLand()).stream()
        .sorted(Comparator.comparing(Territory::getName))
        .filter(
            t ->
                Matches.isTerritoryAllied(player).test(t)
                    && !t.anyUnitsMatch(Matches.enemyUnit(player)))
        .forEach(
            t ->
                t.getMatches(
                        Matches.unitIsOwnedBy(player)
                            .and(Matches.unitIsLand())
                            .and(Matches.unitIsNotInfrastructure())
                            .and(Matches.unitHasMovementLeft()))
                    .forEach(u -> out.put(u, t)));
    return out;
  }

  /**
   * Before the purchase, on the real game: the own troops that will gather in the base and the
   * enemy land units that reach it. The purchase itself is planned after a simulated turn of Hard,
   * where those troops have attacked or left (25/12: 9 captures out of 10 estimated, 5 troops
   * missing).
   */
  static void prepara(final GameState data, final GamePlayer player) {
    synchronized (INIZIO) {
      INIZIO.remove(player.getName());
      SICURA.remove(player.getName());
    }
    final int round = data.getSequence().getRound();
    if (attiva(data, player)
        && base(data, player).filter(t -> sicura(data, player, t)).isPresent()) {
      synchronized (INIZIO) {
        SICURA.put(player.getName(), round);
      }
    }
    if (!attiva(data, player) || round > Config.get().roundRiunione()) {
      return;
    }
    final Optional<Territory> base = base(data, player);
    if (base.isEmpty()) {
      return;
    }
    final Set<Unit> own = ferme(data, player);
    own.addAll(vicine(data, player, base.get()).keySet());
    final List<Unit> enemies = new ArrayList<>();
    RinforzoATerra.vicini(data, base.get(), 2)
        .forEach(
            (t, d) ->
                t
                    .getMatches(
                        Matches.unitIsLand()
                            .and(Matches.unitIsNotInfrastructure())
                            .and(u -> nemico(data, player, u)))
                    .stream()
                    .filter(u -> Portata.movimento(data, u, t) >= d)
                    .forEach(enemies::add));
    synchronized (INIZIO) {
      INIZIO.put(player.getName(), new Truppe(round, List.copyOf(own), List.copyOf(enemies)));
    }
  }

  /** The Axis takes the base (%), with {@code joining} in it and the land around left open. */
  private static double presa(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory base,
      final Collection<Unit> joining,
      final Collection<Unit> leaving,
      final Collection<Unit> enemies) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Set<Territory> open = new LinkedHashSet<>(List.of(base));
    // only the land without enemies is left open: the enemies of a cleared territory do not attack
    open.addAll(
        data.getMap()
            .getNeighbors(
                base,
                t ->
                    !t.isWater()
                        && t.getUnits().stream().noneMatch(u -> player.isAtWar(u.getOwner()))));
    final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
    tm.populateEnemyAttackOptionsOfEveryEnemy(List.copyOf(open), List.of(base));
    final ProTerritory max = tm.getEnemyAttackOptions().getMax(base);
    final Set<Unit> all = new LinkedHashSet<>();
    if (max != null) {
      all.addAll(max.getMaxUnits());
      all.addAll(max.getMaxAmphibUnits());
      all.removeIf(u -> !player.isAtWar(u.getOwner()));
    }
    // the enemy land units that Hard's simulated turn removed: only one nation attacks at a time
    final Optional<GamePlayer> attacker = all.stream().map(Unit::getOwner).findFirst();
    enemies.stream()
        .filter(u -> attacker.map(p -> p.getName().equals(u.getOwner().getName())).orElse(true))
        .forEach(all::add);
    if (all.isEmpty()) {
      return 0;
    }
    final Set<Unit> def =
        new LinkedHashSet<>(
            base.getMatches(
                Matches.isUnitAllied(player)
                    .and(Matches.unitIsLand().or(Matches.unitIsAir()))
                    .and(Matches.unitIsNotInfrastructure())
                    .and(u -> !leaving.contains(u))));
    def.addAll(joining);
    if (def.isEmpty()) {
      return 100;
    }
    final List<Unit> att = new ArrayList<>(all);
    att.sort(Comparator.comparing(u -> u.getId().toString()));
    return calc.calculateBattleResults(
            proData,
            base,
            att,
            List.copyOf(def),
            max == null
                ? List.of()
                : max.getMaxBombardUnits().stream()
                    .filter(u -> player.isAtWar(u.getOwner()))
                    .toList())
        .getWinPercentage();
  }

  // ======================================================================== purchase

  /** The territory where a factory is bought this turn; empty with the switch off. */
  static Optional<Territory> nuovaFabbrica(final ProData proData, final ProOddsCalculator calc) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Config c = Config.get();
    if (!attiva(data, player) || data.getSequence().getRound() > c.roundFabbrica()) {
      return Optional.empty();
    }
    try {
      final Optional<Territory> base = base(data, player).filter(t -> !fabbrica(t));
      if (base.isEmpty()) {
        return base;
      }
      final Truppe start;
      synchronized (INIZIO) {
        start = INIZIO.get(player.getName());
      }
      final boolean known = start != null && start.round() == data.getSequence().getRound();
      final List<Unit> own = known ? start.proprie() : List.of();
      final List<Unit> enemies = known ? start.nemiche() : List.of();
      final double taken = presa(proData, calc, base.get(), own, List.of(), enemies);
      final JsonObject row = new JsonObject();
      row.addProperty("base", base.get().getName());
      row.addProperty("truppe_riunite", own.size());
      row.addProperty("nemici_a_terra", enemies.size());
      row.addProperty("presa_asse_pct", AlleatiR5.round1(taken));
      row.addProperty("costruisce", taken <= c.sogliaFabbrica());
      synchronized (PENDENTI) {
        PENDENTI.put(player.getName(), row);
      }
      return base.filter(t -> taken <= c.sogliaFabbrica());
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] EGITTO UK, fabbrica: " + e);
      return Optional.empty();
    }
  }

  /** No enemy land unit near the base. */
  private static boolean sicura(
      final GameState data, final GamePlayer player, final Territory base) {
    return RinforzoATerra.vicini(data, base, Config.get().passiSicurezza()).keySet().stream()
        .noneMatch(
            t ->
                t.anyUnitsMatch(
                    Matches.unitIsLand()
                        .and(Matches.unitIsNotInfrastructure())
                        .and(u -> nemico(data, player, u))));
  }

  /** A unit of the enemy alliance: the neutrals at war stay where they are. */
  private static boolean nemico(final GameState data, final GamePlayer player, final Unit u) {
    return player.isAtWar(u.getOwner())
        && ProPlusSettings.allianceOf(data, u.getOwner()).isPresent();
  }

  /**
   * The troops for the factory of the base until it is safe (seen at the start of the turn: the
   * purchase is planned after a simulated one); empty without the factory or with the switch off.
   */
  static List<ProPurchaseOrders.Mandatory> ordini(final GameState data, final GamePlayer player) {
    final Config c = Config.get();
    if (!attiva(data, player)
        || data.getSequence().getRound() > c.roundAcquisti()
        || base(data, player).filter(EgittoUk::fabbrica).isEmpty()) {
      return List.of();
    }
    synchronized (INIZIO) {
      final Integer safe = SICURA.get(player.getName());
      if (safe != null && safe == data.getSequence().getRound()) {
        return List.of();
      }
    }
    final int units = unita(data, player);
    return units <= 0
        ? List.of()
        : List.of(new ProPurchaseOrders.Mandatory("truppe_base", c.truppe(), units, c.base()));
  }

  /** EGITTO LEGGERO: only with the base's switch, until the landing is done. */
  static boolean leggera(final GameState data, final GamePlayer player) {
    return attiva(data, player)
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.EGITTO_LEGGERO)
        && data.getSequence().getRound() <= Config.get().leggeroFinoRound();
  }

  /**
   * EGITTO LEGGERO, before the purchase on the real game: the fewest troops with which the base
   * holds the attack the enemy can make now (all of the factory's if not even those are enough);
   * none without a threat. Nothing with the switch off.
   */
  static void preparaLeggera(final ProData proData, final ProOddsCalculator calc) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    synchronized (INIZIO) {
      LEGGERO.remove(player.getName());
    }
    final Optional<Territory> base = base(data, player).filter(EgittoUk::fabbrica);
    if (!leggera(data, player) || base.isEmpty()) {
      return;
    }
    final Config c = Config.get();
    final List<Unit> troops = new ArrayList<>();
    for (int i = 0; i < c.unitaTurno(); i++) {
      troops.addAll(
          data.getUnitTypeList()
              .getUnitTypeOrThrow(c.truppe().get(i % c.truppe().size()))
              .createTemp(1, player));
    }
    final Map<Integer, Double> known = new HashMap<>();
    final int n =
        TieniTesta.minimo(
            c.unitaTurno(),
            k ->
                known.computeIfAbsent(
                    k,
                    x ->
                        presa(
                            proData, calc, base.get(), troops.subList(0, x), List.of(), List.of())),
            c.sogliaGuarnigione());
    final int units = n < 0 ? c.unitaTurno() : n;
    synchronized (INIZIO) {
      LEGGERO.put(player.getName(), new Leggero(data.getSequence().getRound(), units));
    }
    final JsonObject row = new JsonObject();
    row.addProperty("base", base.get().getName());
    row.addProperty("unita_ordinate", units);
    known.forEach((k, w) -> row.addProperty("presa_asse_con_" + k + "_pct", AlleatiR5.round1(w)));
    IndicazioniP6.registra(
        data,
        player,
        TIPO,
        "EGITTO_LEGGERO",
        "prima dello sbarco la base compra solo le truppe che la minaccia richiede",
        row);
  }

  /** The troops ordered this turn. */
  private static int unita(final GameState data, final GamePlayer player) {
    if (!leggera(data, player)) {
      return Config.get().unitaTurno();
    }
    synchronized (INIZIO) {
      final Leggero l = LEGGERO.get(player.getName());
      return l != null && l.round() == data.getSequence().getRound()
          ? l.unita()
          : Config.get().unitaTurno();
    }
  }

  /** The PUs of {@code orders} (pure). */
  static int spesa(
      final List<ProPurchaseOrders.Mandatory> orders, final Map<String, Integer> costs) {
    int out = 0;
    for (final ProPurchaseOrders.Mandatory m : orders) {
      for (int i = 0; i < m.minimum(); i++) {
        out += costs.getOrDefault(m.unitTypes().get(i % m.unitTypes().size()), 0);
      }
    }
    return out;
  }

  /** Writes the turn's factory row on the real game. */
  static void scriviAcquisto(final GameState data, final GamePlayer player) {
    final JsonObject row;
    synchronized (PENDENTI) {
      row = PENDENTI.remove(player.getName());
    }
    if (row != null) {
      final boolean built = row.get("costruisce").getAsBoolean();
      IndicazioniP6.registra(
          data,
          player,
          TIPO,
          built ? "EGITTO_FABBRICA" : "EGITTO_NIENTE_FABBRICA",
          built
              ? "fabbrica nella base al primo turno, per rinforzarla sul posto"
              : "la base non regge il contrattacco: una fabbrica finirebbe all'Asse",
          row);
    }
  }

  // ======================================================================== moves

  /**
   * The combat move of the first rounds: the troops near go into the base and stay there with those
   * already in it. Returns the units that stay. Empty with the switch off. Never throws.
   */
  static Set<Unit> combattimento(
      final ProData proData, final ProOddsCalculator calc, final IMoveDelegate del) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Set<Unit> held = new LinkedHashSet<>();
    if (!attiva(data, player)) {
      return held;
    }
    if (data.getSequence().getRound() > Config.get().roundRiunione()) {
      return guarnigione(proData, calc);
    }
    try {
      final Optional<Territory> base = base(data, player);
      if (base.isEmpty()) {
        return held;
      }
      for (final var e : vicine(data, player, base.get()).entrySet()) {
        final Route route = new Route(e.getValue(), List.of(base.get()));
        if (del.performMove(new MoveDescription(List.of(e.getKey()), route)).isEmpty()) {
          held.add(e.getKey());
        }
      }
      final int moved = held.size();
      held.addAll(ferme(data, player));
      final JsonObject row = new JsonObject();
      row.addProperty("base", base.get().getName());
      row.addProperty("unita_arrivate", moved);
      row.addProperty("unita_ferme", held.size());
      IndicazioniP6.registra(
          data, player, TIPO, "EGITTO_RIUNIONE", "le truppe vicine si riuniscono nella base", row);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] EGITTO UK: " + e);
    }
    return held;
  }

  /**
   * After the gathering, while the base has a factory: the fewest own land units, cheapest first,
   * with which it holds the enemy's answer (all of them if it does not hold anyway). The others are
   * free to attack. Never throws.
   */
  private static Set<Unit> guarnigione(final ProData proData, final ProOddsCalculator calc) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Set<Unit> stay = new LinkedHashSet<>();
    final int round = data.getSequence().getRound();
    final Optional<Territory> base = base(data, player).filter(EgittoUk::fabbrica);
    if (base.isEmpty() || round > Config.get().roundAcquisti()) {
      return stay;
    }
    try {
      final List<Unit> own = new ArrayList<>(proprie(base.get(), player));
      own.sort(
          Comparator.comparingInt((Unit u) -> u.getUnitAttachment().getMovement(player))
              .thenComparing(u -> u.getType().getName())
              .thenComparing(u -> u.getId().toString()));
      double taken = 100;
      for (int n = 0; ; n = Math.min(own.size(), n + 2)) {
        taken = presa(proData, calc, base.get(), List.of(), own.subList(n, own.size()), List.of());
        if (taken <= Config.get().sogliaGuarnigione() || n == own.size()) {
          stay.addAll(own.subList(0, n));
          break;
        }
      }
      synchronized (GUARNIGIONE) {
        GUARNIGIONE.put(player.getName(), new Truppe(round, List.copyOf(stay), List.of()));
      }
      final JsonObject row = new JsonObject();
      row.addProperty("base", base.get().getName());
      row.addProperty("unita_ferme", stay.size());
      row.addProperty("unita_presenti", own.size());
      row.addProperty("presa_asse_pct", AlleatiR5.round1(taken));
      IndicazioniP6.registra(
          data,
          player,
          TIPO,
          "EGITTO_GUARNIGIONE",
          "finche' c'e' la fabbrica resta la guarnigione che basta a tenerla",
          row);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] EGITTO UK, guarnigione: " + e);
    }
    return stay;
  }

  private static List<Unit> proprie(final Territory t, final GamePlayer player) {
    return t.getMatches(
        Matches.unitIsOwnedBy(player)
            .and(Matches.unitIsLand())
            .and(Matches.unitIsNotInfrastructure()));
  }

  /** The own land units that stay in the base this turn; empty with the switch off. */
  static Set<Unit> ferme(final GameState data, final GamePlayer player) {
    final Set<Unit> out = new LinkedHashSet<>();
    if (!attiva(data, player)) {
      return out;
    }
    final int round = data.getSequence().getRound();
    if (round <= Config.get().roundRiunione()) {
      base(data, player).ifPresent(t -> out.addAll(proprie(t, player)));
      return out;
    }
    synchronized (GUARNIGIONE) {
      final Truppe g = GUARNIGIONE.get(player.getName());
      if (g != null && g.round() == round) {
        out.addAll(g.proprie());
      }
    }
    return out;
  }
}
