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
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * DIFESA CASA USA (31/12, Matteo), switch {@code difesa_casa_usa}, off, in no box, data {@value
 * #RESOURCE}. In the real game of 31/12 the Italians landed next to the American home: the
 * counterattack was dropped, four units left for Canada and the loaded convoy sailed away. With
 * enemy troops next to home (or on board near its coast): the infantry it lacks is bought first,
 * the troops it needs stay, a counterattack there is allowed from a lower chance and the loaded
 * convoy that is near goes back and lands. Without such enemies nothing changes.
 */
final class CasaUsa {
  private CasaUsa() {}

  static final String RESOURCE = "proplus/strategia/difesa-casa-usa.json";
  static final String TIPO = "difesa_casa_usa";

  private static final Predicate<Unit> TERRA =
      Matches.unitIsLand().and(Matches.unitIsNotInfrastructure());

  record Config(
      int passiTerra,
      int passiMare,
      double rapporto,
      int fanterieMassime,
      double sogliaVittoria,
      int passiRichiamo) {
    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = CasaUsa.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          final JsonObject p =
              JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                  .getAsJsonObject()
                  .getAsJsonObject("parametri");
          cache = new Config(
                  (int) numero(p, "passi_terra"),
                  (int) numero(p, "passi_mare"),
                  numero(p, "rapporto"),
                  (int) numero(p, "fanterie_massime"),
                  numero(p, "soglia_vittoria"),
                  (int) numero(p, "passi_richiamo"));
        } catch (final IOException e) {
          throw new IllegalStateException("File non valido: " + RESOURCE + ": " + e, e);
        }
      }
      return cache;
    }

    private static double numero(final JsonObject p, final String key) {
      return p.getAsJsonObject(key).get("valore").getAsDouble();
    }
  }

  /** The USA (the nation of the stable force) with the switch on. */
  static boolean attiva(final GameState data, final GamePlayer player) {
    return ForzaStabile.attiva(data, player)
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.DIFESA_CASA_USA);
  }

  private static List<Territory> casa(final GameState data) {
    return ForzaStabile.Config.get().casa().stream()
        .map(data.getMap()::getTerritoryOrNull)
        .filter(java.util.Objects::nonNull)
        .toList();
  }

  static boolean casa(final GameState data, final Territory t) {
    return casa(data).contains(t);
  }

  // ============================================================================ pure rules

  /** The value still missing at home (pure): {@code ratio} times the enemy's, less ours. */
  static double manca(final int enemies, final int ours, final double ratio) {
    return enemies <= 0 ? 0 : Math.max(0, ratio * enemies - ours);
  }

  /** How many units bought at {@code cost} close the gap (pure). */
  static int quante(final double missing, final int cost, final int pus, final int max) {
    return missing <= 0 || cost <= 0
        ? 0
        : (int) Math.min(Math.min(Math.ceil(missing / cost), pus / cost), max);
  }

  // ============================================================================== the board

  /** The enemy land units next to home: on land within the data's steps, or on board near it. */
  static List<Unit> nemici(final GameState data, final GamePlayer player) {
    final Config c = Config.get();
    final List<Territory> home = casa(data);
    final Set<Territory> near = new LinkedHashSet<>(home);
    for (final Territory h : home) {
      near.addAll(data.getMap().getNeighbors(h, c.passiTerra(), Matches.territoryIsLand()));
    }
    near.addAll(
        SbarcoConcentrato.distanze(
                data,
                ForzaStabile.porti(data, ForzaStabile.Config.get().casa()),
                c.passiMare(),
                Territory::isWater)
            .keySet());
    final List<Unit> out = new ArrayList<>();
    near.forEach(
        t -> out.addAll(t.getMatches(TERRA.and(u -> player.isAtWar(u.getOwner())))));
    return out;
  }

  private static List<Unit> nostri(final GameState data, final GamePlayer player) {
    final List<Unit> out = new ArrayList<>();
    casa(data)
        .forEach(
            t -> out.addAll(t.getMatches(TERRA.and(Matches.unitIsOwnedBy(player)))));
    return out;
  }

  private static int valore(final Collection<Unit> units, final Map<String, Integer> costs) {
    return units.stream().mapToInt(u -> costs.getOrDefault(u.getType().getName(), 0)).sum();
  }

  // ============================================================================== the turn

  /** The infantry to buy first (0: switch off, no enemy near, enough troops at home). */
  static int fanterie(
      final GameState data,
      final GamePlayer player,
      final Map<String, Integer> costs,
      final int pus) {
    if (!attiva(data, player)) {
      return 0;
    }
    final Config c = Config.get();
    final int enemies = valore(nemici(data, player), costs);
    final int ours = valore(nostri(data, player), costs);
    final int n =
        quante(
            manca(enemies, ours, c.rapporto()),
            costs.getOrDefault("infantry", 0),
            pus,
            c.fanterieMassime());
    if (n > 0) {
      final JsonObject row = new JsonObject();
      row.addProperty("nemici_pu", enemies);
      row.addProperty("nostri_pu", ours);
      row.addProperty("fanterie", n);
      IndicazioniP6.registra(
          data, player, TIPO, "CASA_ACQUISTO", "nemici accanto a casa: prima la fanteria", row);
    }
    return n;
  }

  /** The troops and planes at home that stay there: what the enemy near asks for. */
  static Set<Unit> ferme(final GameState data, final GamePlayer player) {
    final Set<Unit> out = new LinkedHashSet<>();
    if (!attiva(data, player)) {
      return out;
    }
    final Map<String, Integer> costs = Impegno.costiAcquisto(data, player);
    final int enemies = valore(nemici(data, player), costs);
    if (enemies == 0) {
      return out;
    }
    final double needed = Config.get().rapporto() * enemies;
    final List<Unit> ours = new ArrayList<>(nostri(data, player));
    ours.sort(
        Comparator.comparingInt((Unit u) -> costs.getOrDefault(u.getType().getName(), 0))
            .thenComparing(u -> u.getId().toString()));
    int sum = 0;
    for (final Unit u : ours) {
      if (sum >= needed) {
        break;
      }
      out.add(u);
      sum += costs.getOrDefault(u.getType().getName(), 0);
    }
    // the planes only while the troops are not enough
    if (sum < needed) {
      casa(data)
          .forEach(
              t ->
                  out.addAll(
                      t.getMatches(Matches.unitIsAir().and(Matches.unitIsOwnedBy(player)))));
    }
    final JsonObject row = new JsonObject();
    row.addProperty("nemici_pu", enemies);
    row.addProperty("nostri_pu", valore(ours, costs));
    row.add("ferme", TrasportiProtetti.perTipo(List.copyOf(out)));
    IndicazioniP6.registra(
        data,
        player,
        TIPO,
        "CASA_MINACCIATA",
        "nemici accanto a casa: le truppe che servono restano",
        row);
    return out;
  }

  /**
   * The home sea zones the loaded convoy goes back to, the nearest first (empty: no recall): with
   * enemies near, a home still short of troops and the convoy within the data's steps.
   */
  static List<Territory> richiamo(
      final GameData data, final GamePlayer player, final List<Unit> onBoard) {
    if (onBoard.isEmpty() || !attiva(data, player)) {
      return List.of();
    }
    final Map<String, Integer> costs = Impegno.costiAcquisto(data, player);
    final List<Unit> ours = new ArrayList<>(nostri(data, player));
    // those bought this turn are placed at home
    player.getUnitCollection().getUnits().stream().filter(TERRA).forEach(ours::add);
    if (manca(valore(nemici(data, player), costs), valore(ours, costs), Config.get().rapporto())
        <= 0) {
      return List.of();
    }
    final Predicate<Territory> free = SbarcoConcentrato.libera(player);
    final Set<Territory> at = new LinkedHashSet<>();
    for (final Territory t : data.getMap().getTerritories()) {
      if (t.isWater() && onBoard.stream().anyMatch(t.getUnits()::contains)) {
        at.add(t);
      }
    }
    final Map<Territory, Integer> d =
        SbarcoConcentrato.distanze(data, at, Config.get().passiRichiamo(), free);
    return ForzaStabile.porti(data, ForzaStabile.Config.get().casa()).stream()
        .filter(z -> free.test(z) && d.containsKey(z))
        .filter(z -> terra(data, player, z) != null)
        .sorted(Comparator.comparingInt((Territory z) -> d.get(z)).thenComparing(Territory::getName))
        .toList();
  }

  private static @Nullable Territory terra(
      final GameState data, final GamePlayer player, final Territory z) {
    return casa(data).stream()
        .filter(t -> t.isOwnedBy(player) && data.getMap().getNeighbors(z).contains(t))
        .findFirst()
        .orElse(null);
  }

  /** The troops on board of {@code there} land at home from {@code z}; how many. */
  static int sbarca(
      final GameData data,
      final GamePlayer player,
      final IMoveDelegate del,
      final List<Unit> there,
      final Territory z) {
    final Territory land = terra(data, player, z);
    if (land == null) {
      return 0;
    }
    int n = 0;
    for (final Unit tr : there) {
      final List<Unit> cargo = List.copyOf(tr.getTransporting());
      if (cargo.isEmpty()) {
        continue;
      }
      final var err = del.performMove(new MoveDescription(cargo, new Route(z, land)));
      if (err.isEmpty()) {
        n += cargo.size();
      } else {
        ProLogger.warn("[Pro+] DIFESA CASA USA, sbarco: " + err.get());
      }
    }
    return n;
  }

  static void contrattacco(
      final GameState data, final GamePlayer player, final Territory t, final double win) {
    final JsonObject row = new JsonObject();
    row.addProperty("territorio", t.getName());
    row.addProperty("vittoria_pct", AlleatiR5.round1(win));
    IndicazioniP6.registra(
        data, player, TIPO, "CASA_CONTRATTACCO", "contrattacco in casa non fermato", row);
  }
}
