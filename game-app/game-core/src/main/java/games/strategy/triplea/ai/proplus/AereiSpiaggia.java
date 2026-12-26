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
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProMatches;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.delegate.AbstractMoveDelegate;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.annotation.Nullable;

/**
 * AEREI SULLA SPIAGGIA (25/12, Matteo), switch {@code aerei_spiaggia}, off, in no box, data {@value
 * #RESOURCE}: the nations that move after the USA and before the enemy land their planes on the
 * beachheads. A nation cannot land planes where it conquered in the same turn, but it can where an
 * ally did.
 *
 * <ol>
 *   <li>The USA count those planes when they estimate whether a landing holds ({@link #previsti}).
 *   <li><b>Combat move</b> ({@link #riserva}): the fewest planes that make a beachhead hold stay
 *       out of Hard's attacks.
 *   <li><b>Non-combat move</b> ({@link #nonCombattimento}): chosen again after the battles, with
 *       every plane that still reaches the place, and landed.
 * </ol>
 *
 * <p>The planes the capital needs stay there. While the joint landing is prepared ({@link
 * SpiaggiaComune}) the planes wait at home, and the UK buys fighters up to a goal.
 */
public final class AereiSpiaggia {
  private AereiSpiaggia() {}

  public static final String RESOURCE = "proplus/strategia/aerei-spiaggia.json";
  static final String TIPO = "aerei_spiaggia";

  record Config(
      String usa,
      List<String> nazioni,
      List<String> tipi,
      double sogliaTenuta,
      double sogliaCapitale,
      int massimo,
      int obiettivo,
      int acquistiPerTurno) {

    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = AereiSpiaggia.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          cache =
              parse(
                  JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                      .getAsJsonObject());
        } catch (final IOException e) {
          throw new IllegalStateException("File degli aerei sulla spiaggia non valido: " + e, e);
        }
      }
      return cache;
    }

    static Config parse(final JsonObject o) {
      final JsonObject p = o.getAsJsonObject("parametri");
      return new Config(
          v(o, "usa").getAsString(),
          strings(v(o, "nazioni")),
          strings(v(p, "tipi")),
          v(p, "soglia_tenuta").getAsDouble(),
          v(p, "soglia_capitale").getAsDouble(),
          v(p, "teste_massime").getAsInt(),
          v(p, "aerei_obiettivo").getAsInt(),
          v(p, "acquisti_per_turno").getAsInt());
    }

    private static JsonElement v(final JsonObject o, final String key) {
      return o.getAsJsonObject(key).get("valore");
    }

    private static List<String> strings(final JsonElement e) {
      final List<String> out = new ArrayList<>();
      e.getAsJsonArray().forEach(x -> out.add(x.getAsString()));
      return List.copyOf(out);
    }
  }

  /** On, and {@code player} is a nation that lands its planes. */
  static boolean attiva(@Nullable final GameState data, @Nullable final GamePlayer player) {
    return data != null
        && player != null
        && (compra(data, player)
            // SBARCO UK: the USA's planes too, on the beach the UK took the round before
            || ScortaMinaccia.attiva(data, player)
            || (SbarcoUk.acceso(data, player)
                && (Config.get().nazioni().contains(player.getName())
                    || player.getName().equals(Config.get().usa()))));
  }

  /** The switch of this rule is on: the nation also buys the fighters. */
  static boolean compra(final GameState data, final GamePlayer player) {
    return Config.get().nazioni().contains(player.getName())
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.AEREI_SPIAGGIA);
  }

  /** {@code nation} moves after {@code player} in the round. */
  private static boolean dopo(
      final GameState data, final GamePlayer player, final GamePlayer nation) {
    int mine = -1;
    int theirs = -1;
    int i = 0;
    for (final var step : data.getSequence().getSteps()) {
      if (mine < 0 && player.equals(step.getPlayerId())) {
        mine = i;
      }
      if (theirs < 0 && nation.equals(step.getPlayerId())) {
        theirs = i;
      }
      i++;
    }
    return theirs > mine;
  }

  // ======================================================================== planes

  /**
   * The planes on land of {@code nation} that reach {@code t}, the nearest first. {@code next}:
   * with the movement of the nation's next turn, else with what is left now.
   */
  private static Map<Unit, Route> inPortata(
      final GameState data, final GamePlayer nation, final Territory t, final boolean next) {
    final Map<Unit, Route> found = new LinkedHashMap<>();
    for (final Territory x : data.getMap().getTerritories()) {
      if (x.isWater() || x.equals(t)) {
        continue;
      }
      for (final Unit u : x.getMatches(Matches.unitIsOwnedBy(nation))) {
        if (!Config.get().tipi().contains(u.getType().getName())) {
          continue;
        }
        final int moves = next ? Portata.movimento(data, u, x) : u.getMovementLeft().intValue();
        final int straight = data.getMap().getDistance(x, t);
        if (straight < 0 || straight > moves) {
          continue;
        }
        data.getMap()
            .getRouteForUnit(
                x, t, ProMatches.territoryCanMoveAirUnits(data, nation, false), u, nation)
            .filter(r -> r.numberOfSteps() <= moves)
            .ifPresent(r -> found.put(u, r));
      }
    }
    final List<Unit> order = new ArrayList<>(found.keySet());
    order.sort(
        Comparator.comparingInt((Unit u) -> found.get(u).numberOfSteps())
            .thenComparing(u -> u.getType().getName())
            .thenComparing(u -> u.getId().toString()));
    final Map<Unit, Route> out = new LinkedHashMap<>();
    order.forEach(u -> out.put(u, found.get(u)));
    return out;
  }

  /** The planes of {@code planes}, at sea, that reach {@code t} with what is left now. */
  private static Map<Unit, Route> dalMare(
      final GameState data, final GamePlayer player, final Territory t, final Set<Unit> planes) {
    final Map<Unit, Route> out = new LinkedHashMap<>();
    if (planes.isEmpty()) {
      return out;
    }
    for (final Territory z : data.getMap().getTerritories()) {
      if (!z.isWater()) {
        continue;
      }
      for (final Unit u : planes) {
        if (z.getUnits().contains(u)) {
          data.getMap()
              .getRouteForUnit(
                  z, t, ProMatches.territoryCanMoveAirUnits(data, player, false), u, player)
              .filter(r -> r.numberOfSteps() <= u.getMovementLeft().intValue())
              .ifPresent(r -> out.put(u, r));
        }
      }
    }
    return out;
  }

  /** The fighters to buy (pure): up to the goal, a few a turn, within {@code pus}. */
  static int daComprare(final int planes, final int pus, final int cost, final Config c) {
    return cost <= 0
        ? 0
        : Math.max(0, Math.min(Math.min(c.obiettivo() - planes, c.acquistiPerTurno()), pus / cost));
  }

  /** The planes of {@code player} that can be at {@code home} next turn. */
  static int vicini(final GameState data, final GamePlayer player, final Territory home) {
    return inPortata(data, player, home, true).size() + propri(player, home).size();
  }

  private static List<Unit> propri(final GamePlayer player, final Territory t) {
    return List.copyOf(
        t.getMatches(
            u -> u.isOwnedBy(player) && Config.get().tipi().contains(u.getType().getName())));
  }

  /**
   * While the joint landing is prepared the planes wait at the home the landing starts from: the
   * ones there stay, the ones that reach it land there. Returns them.
   */
  private static Set<Unit> aCasa(
      final ProData proData, final IMoveDelegate del, final Set<Unit> busy) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Territory home =
        data.getMap().getTerritoryOrNull(QuotaOvestUk.Config.get().casa().get(0));
    if (home == null
        || player.getName().equals(Config.get().usa())
        || !SpiaggiaComune.inPreparazione(data, player)
        || !(home.isOwnedBy(player) || player.isAllied(home.getOwner()))) {
      return Set.of();
    }
    final Set<Unit> out = new LinkedHashSet<>(propri(player, home));
    out.removeAll(busy);
    for (final var e : inPortata(data, player, home, false).entrySet()) {
      if (!busy.contains(e.getKey())
          && del.performMove(new MoveDescription(List.of(e.getKey()), e.getValue())).isEmpty()) {
        out.add(e.getKey());
      }
    }
    return out;
  }

  /** The planes the capital of {@code nation} needs: they do not leave it. */
  private static Set<Unit> perLaCapitale(
      final ProData proData, final ProOddsCalculator calc, final GamePlayer nation) {
    final Set<Unit> out = new LinkedHashSet<>();
    for (final Territory x : proData.getData().getMap().getTerritories()) {
      if (x.isWater()
          || !x.isOwnedBy(nation)
          || !TerritoryAttachment.get(x).map(TerritoryAttachment::isCapital).orElse(false)) {
        continue;
      }
      final List<Unit> planes = new ArrayList<>();
      final List<Unit> others = new ArrayList<>();
      for (final Unit u : difensori(proData.getPlayer(), x)) {
        (u.isOwnedBy(nation) && Config.get().tipi().contains(u.getType().getName())
                ? planes
                : others)
            .add(u);
      }
      planes.sort(Comparator.comparing(u -> u.getId().toString()));
      final Attacco a = attacco(proData, calc, x);
      final int k =
          TieniTesta.minimo(
              planes.size(),
              n -> a.vittoria(proData, calc, x, others, planes.subList(0, n)),
              Config.get().sogliaCapitale());
      out.addAll(k < 0 ? planes : planes.subList(0, k));
    }
    return out;
  }

  /**
   * The planes of the nations after the USA that can defend {@code t} (now the enemy's) before the
   * enemy moves. Empty with the switch off or for another player.
   */
  static List<Unit> previsti(
      final ProData proData, final ProOddsCalculator calc, final Territory t) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final boolean uk =
        SbarcoUk.acceso(data, player)
            && player.getName().equals(SpiaggiaComune.Config.get().regnoUnito());
    if (!player.getName().equals(Config.get().usa()) && !uk) {
      return List.of();
    }
    final List<Unit> out = new ArrayList<>();
    for (final String n : Config.get().nazioni()) {
      final GamePlayer nation = data.getPlayerList().getPlayerId(n);
      if (nation == null
          || nation.equals(player)
          || !player.isAllied(nation)
          || !attiva(data, nation)
          || (uk && !dopo(data, player, nation))) {
        continue;
      }
      final Set<Unit> reach = inPortata(data, nation, t, true).keySet();
      if (!reach.isEmpty()) {
        final Set<Unit> home = perLaCapitale(proData, calc, nation);
        reach.stream().filter(u -> !home.contains(u)).forEach(out::add);
      }
    }
    return out;
  }

  // ======================================================================== battle

  /** The enemy's best attack on a territory. */
  private record Attacco(List<Unit> unita, List<Unit> bombardamento) {
    double vittoria(
        final ProData proData,
        final ProOddsCalculator calc,
        final Territory t,
        final Collection<Unit> others,
        final Collection<Unit> planes) {
      if (unita.isEmpty()) {
        return 0;
      }
      final List<Unit> def = new ArrayList<>(others);
      def.addAll(planes);
      return def.isEmpty()
          ? 100
          : calc.calculateBattleResults(proData, t, unita, def, bombardamento).getWinPercentage();
    }
  }

  private static Attacco attacco(
      final ProData proData, final ProOddsCalculator calc, final Territory t) {
    final GamePlayer player = proData.getPlayer();
    final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
    tm.populateEnemyAttackOptionsOfEveryEnemy(List.of(t), List.of(t));
    final ProTerritory max = tm.getEnemyAttackOptions().getMax(t);
    if (max == null) {
      return new Attacco(List.of(), List.of());
    }
    final Set<Unit> all = new LinkedHashSet<>(max.getMaxUnits());
    all.addAll(max.getMaxAmphibUnits());
    return new Attacco(
        all.stream()
            .filter(u -> player.isAtWar(u.getOwner()))
            .sorted(Comparator.comparing(u -> u.getId().toString()))
            .toList(),
        max.getMaxBombardUnits().stream().filter(u -> player.isAtWar(u.getOwner())).toList());
  }

  private static List<Unit> difensori(final GamePlayer player, final Territory t) {
    return List.copyOf(
        t.getMatches(
            Matches.isUnitAllied(player)
                .and(Matches.unitIsLand().or(Matches.unitIsAir()))
                .and(Matches.unitIsNotInfrastructure())));
  }

  /** The planes the last reserve keeps for a beachhead: nation → its round and their ids. */
  private static final Map<String, Map.Entry<Integer, Set<String>>> TENUTI =
      new java.util.concurrent.ConcurrentHashMap<>();

  /** The plane defends a beachhead this turn: it does not go back to a carrier. */
  static boolean tenuto(final GameState data, final GamePlayer player, final Unit plane) {
    final var kept = TENUTI.get(player.getName());
    return kept != null
        && kept.getKey() == data.getSequence().getRound()
        && ScortaMinaccia.attiva(data, player)
        && kept.getValue().contains(plane.getId().toString());
  }

  // ======================================================================== plan

  /** Who defends which beachhead, with the route of the planes that are not there yet. */
  private record Piano(Map<Territory, Map<Unit, Optional<Route>>> aerei, JsonArray teste) {
    int totale() {
      return aerei.values().stream().mapToInt(Map::size).sum();
    }
  }

  /** {@code arriving}: the units that reach a beachhead later in the turn. */
  private static Piano piano(
      final ProData proData,
      final ProOddsCalculator calc,
      final Map<Territory, List<Unit>> arriving) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Config c = Config.get();
    final Map<Territory, Map<Unit, Optional<Route>>> out = new LinkedHashMap<>();
    final JsonArray rows = new JsonArray();
    final Map<Territory, Double> value = TieniTesta.teste(proData, TieniTesta.Config.get());
    final List<Territory> order = new ArrayList<>(value.keySet());
    order.sort(
        Comparator.<Territory>comparingDouble(value::get)
            .reversed()
            .thenComparing(Territory::getName));
    // no plane lands where its own nation conquered this turn
    order.removeIf(t -> AbstractMoveDelegate.getBattleTracker(data).wasConquered(t));
    final Set<Unit> used = new LinkedHashSet<>();
    // SCORTA SULLA MINACCIA: also the fighters the carriers can do without (switch off: none)
    final Set<Unit> atSea = new LinkedHashSet<>();
    if (!order.isEmpty()) {
      used.addAll(perLaCapitale(proData, calc, player));
      atSea.addAll(ScortaMinaccia.cacciaLiberi(proData, calc));
    }
    for (final Territory t : order.subList(0, Math.min(c.massimo(), order.size()))) {
      final Map<Unit, Optional<Route>> reach = new LinkedHashMap<>();
      final List<Unit> others = new ArrayList<>();
      for (final Unit u : difensori(player, t)) {
        if (u.isOwnedBy(player) && Matches.unitIsAir().test(u)) {
          if (c.tipi().contains(u.getType().getName())) {
            reach.put(u, Optional.empty());
          }
        } else {
          others.add(u);
        }
      }
      others.addAll(arriving.getOrDefault(t, List.of()));
      inPortata(data, player, t, false).forEach((u, r) -> reach.put(u, Optional.of(r)));
      dalMare(data, player, t, atSea).forEach((u, r) -> reach.put(u, Optional.of(r)));
      reach.keySet().removeAll(used);
      final Attacco a = attacco(proData, calc, t);
      final List<Unit> planes = List.copyOf(reach.keySet());
      if (ScortaMinaccia.attiva(data, player)
          && a.vittoria(proData, calc, t, others, planes) > c.sogliaTenuta()) {
        // only with the troops the ally can land right after
        ReteSbarchi.rinforzi(data, player, t).stream()
            .filter(u -> !others.contains(u))
            .forEach(others::add);
      }
      final double none = a.vittoria(proData, calc, t, others, List.of());
      final int k =
          TieniTesta.minimo(
              planes.size(),
              n -> a.vittoria(proData, calc, t, others, planes.subList(0, n)),
              c.sogliaTenuta());
      final JsonObject o = new JsonObject();
      o.addProperty("territorio", t.getName());
      o.addProperty("valore", AlleatiR5.round1(value.get(t)));
      o.add("asse_per_tipo", TrasportiProtetti.perTipo(a.unita()));
      o.add("difesa_per_tipo", TrasportiProtetti.perTipo(others));
      o.addProperty("ripresa_senza_aerei_pct", AlleatiR5.round1(none));
      o.add("aerei_in_portata", TrasportiProtetti.perTipo(planes));
      o.addProperty("aerei_scelti", Math.max(0, k));
      o.addProperty("stato", k < 0 ? "non_regge" : k == 0 ? "regge_da_sola" : "regge_con_aerei");
      if (k < 0 && !planes.isEmpty()) {
        o.addProperty(
            "ripresa_con_tutti_pct",
            AlleatiR5.round1(a.vittoria(proData, calc, t, others, planes)));
      }
      rows.add(o);
      if (k > 0) {
        final Map<Unit, Optional<Route>> mine = new LinkedHashMap<>();
        planes.subList(0, k).forEach(u -> mine.put(u, reach.get(u)));
        out.put(t, mine);
        used.addAll(mine.keySet());
      }
    }
    return new Piano(out, rows);
  }

  // ======================================================================== moves

  /**
   * The combat move: the planes kept out of Hard's attacks. {@code arriving}: the troops already
   * kept for a beachhead. Empty with the switch off. Never throws.
   */
  static Set<Unit> riserva(
      final ProData proData,
      final ProOddsCalculator calc,
      final Map<Territory, List<Unit>> arriving) {
    if (!attiva(proData.getData(), proData.getPlayer())) {
      return Set.of();
    }
    try {
      final Piano p = piano(proData, calc, arriving);
      final Set<Unit> out = new LinkedHashSet<>();
      p.aerei().values().forEach(m -> out.addAll(m.keySet()));
      final Set<String> ids = new LinkedHashSet<>();
      out.forEach(u -> ids.add(u.getId().toString()));
      TENUTI.put(
          proData.getPlayer().getName(),
          Map.entry(proData.getData().getSequence().getRound(), Set.copyOf(ids)));
      if (!p.teste().isEmpty()) {
        registra(proData, "AEREI_SPIAGGIA_RISERVA", "aerei tenuti per le teste di ponte", p, 0);
      }
      return out;
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] AEREI SPIAGGIA, riserva: " + e);
      return Set.of();
    }
  }

  /** The non-combat move: the planes land on the beachheads. Returns the planes that defend one. */
  static Set<Unit> nonCombattimento(
      final ProData proData, final ProOddsCalculator calc, final IMoveDelegate del) {
    final Set<Unit> done = new LinkedHashSet<>();
    if (!attiva(proData.getData(), proData.getPlayer())) {
      return done;
    }
    final Piano p = piano(proData, calc, Map.of());
    int landed = 0;
    for (final Map<Unit, Optional<Route>> m : p.aerei().values()) {
      for (final var e : m.entrySet()) {
        if (e.getValue().isEmpty()) {
          done.add(e.getKey());
          continue;
        }
        final Optional<String> err =
            del.performMove(new MoveDescription(List.of(e.getKey()), e.getValue().get()));
        if (err.isEmpty()) {
          done.add(e.getKey());
          landed++;
        } else {
          ProLogger.warn("[Pro+] AEREI SPIAGGIA: " + err.get());
        }
      }
    }
    if (!p.teste().isEmpty()) {
      registra(
          proData,
          landed > 0 ? "AEREI_SPIAGGIA_ATTERRATI" : "AEREI_SPIAGGIA_NESSUNO",
          landed > 0
              ? "gli aerei atterrano sulla testa di ponte e la fanno reggere"
              : "nessun aereo nuovo sulle teste di ponte",
          p,
          landed);
    }
    done.addAll(aCasa(proData, del, done));
    return done;
  }

  private static void registra(
      final ProData proData, final String code, final String why, final Piano p, final int landed) {
    final JsonObject row = new JsonObject();
    row.add("teste", p.teste());
    row.addProperty("aerei_scelti", p.totale());
    row.addProperty("aerei_atterrati", landed);
    IndicazioniP6.registra(proData.getData(), proData.getPlayer(), TIPO, code, why, row);
  }
}
