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
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProMatches;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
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
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * Step SPOLA (21/12, Matteo: "questa dovrebbe essere una di base che vale per tutti (USA ed UK,
 * anche Italia)"): the empty transports go back where troops wait. Switch {@code spola}, off, in no
 * box until it wins its measurement. For the nations of {@code spola.json}, in the non-combat move
 * before Hard's:
 *
 * <ol>
 *   <li>The ports: coastal allied land with own free troops (the guard of capitals and factories
 *       stays, as in the chain's shuttle) and the own factories on the coast (home: they count also
 *       the transport cost of what they can place this turn). With {@code orchestratore_ovest} the
 *       USA keep only home.
 *   <li>Each empty transport, nearest first, is booked by the nearest port whose free troops (net
 *       of the transports already booked there) fill at least {@code carico_minimo}. Two passes
 *       (fix of 23/12): first only the troops that are there now, then, for the transports left,
 *       also what the home factories can place (before, a factory without troops came first in the
 *       alphabet and took the transports from the troops of the port next to it).
 *   <li>It moves toward the port, stopping at the farthest zone of the route where the realistic
 *       enemy attack wins at most {@code soglia_rischio} against what stops there (the transport
 *       and the own and allied ships covering it); no safe stop: it stays if where it is is safe,
 *       otherwise it takes the least risky stop.
 *   <li>Arrived at the port this turn: with {@code sbarco_concentrato} (USA, UK) it loads and the
 *       full transport goes to the gathering; without it (Italy) it waits there and Hard loads it.
 *       It loads from every port on its sea zone, its own first (fix of 23/12: Eastern and Central
 *       United States share 101 Sea Zone).
 * </ol>
 *
 * Hard's rule for empty transports (lowest "load value" first, troops weigh 0.1 each against 0.5 a
 * turn of travel, every stop must be held) is not touched: the transports this lever moves are held
 * out of Hard's non-combat move, the others stay Hard's. Every turn writes one row (tipo {@code
 * spola_trasporti}).
 */
public final class Spola {
  private Spola() {}

  public static final String RESOURCE = "proplus/strategia/spola.json";
  static final String TIPO = "spola_trasporti";

  record Config(
      List<String> nazioni,
      int raggio,
      int caricoMinimo,
      int produzionePerCarico,
      double sogliaRischio,
      boolean soloPatriaConOrchestratore) {

    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = Spola.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          cache =
              parse(
                  JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                      .getAsJsonObject());
        } catch (final IOException e) {
          throw new IllegalStateException("File dello step SPOLA non valido: " + e, e);
        }
      }
      return cache;
    }

    static Config parse(final JsonObject o) {
      final List<String> nations = new ArrayList<>();
      v(o, "nazioni").getAsJsonArray().forEach(e -> nations.add(e.getAsString()));
      final JsonObject p = o.getAsJsonObject("parametri");
      return new Config(
          List.copyOf(nations),
          v(p, "raggio").getAsInt(),
          v(p, "carico_minimo").getAsInt(),
          v(p, "produzione_per_carico").getAsInt(),
          v(p, "soglia_rischio").getAsDouble(),
          v(p, "solo_patria_con_orchestratore").getAsBoolean());
    }

    private static JsonElement v(final JsonObject o, final String key) {
      final JsonElement e = o.get(key);
      return e.isJsonObject() && e.getAsJsonObject().has("valore")
          ? e.getAsJsonObject().get("valore")
          : e;
    }
  }

  /** {@code spola} on for {@code player} (a nation of the data, played by Pro+). */
  static boolean attiva(final GameState data, @Nullable final GamePlayer player) {
    if (player == null || data == null || !Config.get().nazioni().contains(player.getName())) {
      return false;
    }
    return Stratega.gioca(data, player)
        && ProPlusSettings.allianceOf(data, player)
            .map(a -> StrategaInterruttori.SPOLA.acceso(data.getProperties(), a))
            .orElse(false);
  }

  // ======================================================================== pure rules

  /** A port's free load: the troops' transport cost, plus what a home factory can place (pure). */
  static int caricoLibero(final int truppe, final boolean fabbrica, final int produzione) {
    return truppe + (fabbrica ? Math.max(0, produzione) * Config.get().produzionePerCarico() : 0);
  }

  /** A port worth the trip: its free load still fills {@code minimo} (pure). */
  static boolean valeIlViaggio(final int libero, final int minimo) {
    return libero >= minimo;
  }

  /**
   * The stop along a route (pure): the farthest index whose risk is at most {@code soglia}; none: 0
   * (stay) if staying is safe, otherwise the index of the least risk (the farthest on ties). {@code
   * rischi[0]} is where the transport is.
   */
  static int tappa(final double[] rischi, final double soglia) {
    for (int i = rischi.length - 1; i >= 1; i--) {
      if (rischi[i] <= soglia) {
        return i;
      }
    }
    if (rischi.length == 0 || rischi[0] <= soglia) {
      return 0;
    }
    int best = 0;
    for (int i = 1; i < rischi.length; i++) {
      if (rischi[i] <= rischi[best]) {
        best = i;
      }
    }
    return best;
  }

  // ======================================================================== the move

  /** A port: its land, the free troops, the load left to book, whether it is a home factory. */
  static final class Porto {
    final Territory terra;
    final List<Unit> truppe;
    final List<Territory> zone;
    final boolean fabbrica;

    /** What the home factory can still place, counted only in the second pass of the bookings. */
    final int produzione;

    int libero;

    Porto(
        final Territory terra,
        final List<Unit> truppe,
        final List<Territory> zone,
        final boolean fabbrica,
        final int produzione,
        final int libero) {
      this.terra = terra;
      this.truppe = truppe;
      this.zone = zone;
      this.fabbrica = fabbrica;
      this.produzione = produzione;
      this.libero = libero;
    }
  }

  /** A transport, a port it can reach, the port's nearest zone and its distance. */
  record Coppia(Unit tr, Porto port, Territory zone, int dist) {}

  /**
   * The bookings, nearest pairs first (ties by the port's name): first on the troops that are there
   * only, then, for the transports left, also on what the home factories can place.
   */
  static Map<Unit, Coppia> prenota(
      final List<Coppia> pairs, final List<Porto> ports, final int minimo) {
    final List<Coppia> sorted = new ArrayList<>(pairs);
    sorted.sort(
        Comparator.comparingInt(Coppia::dist)
            .thenComparing(c -> c.port().terra.getName())
            .thenComparing(c -> c.tr().getId().toString()));
    final Map<Unit, Coppia> booked = new LinkedHashMap<>();
    for (final boolean production : new boolean[] {false, true}) {
      if (production) {
        ports.forEach(p -> p.libero = Math.max(0, p.libero) + p.produzione);
      }
      for (final Coppia c : sorted) {
        if (booked.containsKey(c.tr()) || !valeIlViaggio(c.port().libero, minimo)) {
          continue;
        }
        booked.put(c.tr(), c);
        c.port().libero -= c.tr().getUnitAttachment().getTransportCapacity();
      }
    }
    return booked;
  }

  /**
   * The shuttle of the turn (real board, before Hard's non-combat move). Returns the transports
   * loaded now ({@code carica}: with sbarco_concentrato); adds every transport and unit it moved to
   * {@code held}. Never throws.
   */
  static List<Unit> esegui(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final Set<Unit> held,
      final boolean carica) {
    final List<Unit> loadedNow = new ArrayList<>();
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    try {
      final Config cfg = Config.get();
      final Predicate<Territory> free = SbarcoConcentrato.libera(player);
      final List<Unit> empty = new ArrayList<>();
      for (final Unit tr : ForzaSbarco.trasporti(data, player)) {
        if (!tr.isTransporting()
            && tr.getUnloaded().isEmpty()
            && tr.getMovementLeft().signum() > 0
            && !held.contains(tr)) {
          empty.add(tr);
        }
      }
      if (empty.isEmpty()) {
        return loadedNow;
      }
      final Map<Unit, Territory> where = posizioni(data, empty);
      final List<Porto> ports = porti(proData, calc, held, free, cfg);
      // the bookings: nearest pairs first
      final List<Coppia> pairs = new ArrayList<>();
      for (final Unit tr : empty) {
        final Territory from = where.get(tr);
        if (from == null) {
          continue;
        }
        final Map<Territory, Integer> d =
            SbarcoConcentrato.distanze(data, List.of(from), cfg.raggio(), free);
        for (final Porto p : ports) {
          Territory bestZone = null;
          int best = Integer.MAX_VALUE;
          for (final Territory z : p.zone) {
            final Integer x = d.get(z);
            if (x != null && x < best) {
              best = x;
              bestZone = z;
            }
          }
          if (bestZone != null) {
            pairs.add(new Coppia(tr, p, bestZone, best));
          }
        }
      }
      final Map<Unit, Coppia> booked = prenota(pairs, ports, Math.max(1, cfg.caricoMinimo()));
      // the routes and their stops, then one estimate of the enemy attack on every stop
      final Map<Unit, Route> routes = new LinkedHashMap<>();
      final Set<Territory> stops = new LinkedHashSet<>();
      for (final Coppia c : booked.values()) {
        final Territory from = where.get(c.tr());
        final Optional<Route> r =
            SbarcoConcentrato.rottaVerso(data, player, from, c.zone(), List.of(c.tr()));
        if (r.isEmpty()) {
          continue;
        }
        routes.put(c.tr(), r.get());
        stops.addAll(r.get().getAllTerritories());
      }
      final Map<Territory, Double> risk = rischi(proData, calc, stops);
      int moved = 0;
      int arrived = 0;
      int stayed = 0;
      int risky = 0;
      int loadedUnits = 0;
      final Map<String, Integer> perPort = new java.util.TreeMap<>();
      final Map<String, Integer> emptyAt = new java.util.TreeMap<>();
      for (final var e : routes.entrySet()) {
        final Unit tr = e.getKey();
        final Coppia c = booked.get(tr);
        final List<Territory> all = e.getValue().getAllTerritories();
        final double[] rs = new double[all.size()];
        for (int i = 0; i < all.size(); i++) {
          rs[i] = risk.getOrDefault(all.get(i), 0.0);
        }
        final int k = tappa(rs, cfg.sogliaRischio());
        if (rs[k] > cfg.sogliaRischio()) {
          risky++;
        }
        final Territory z;
        if (all.size() == 1 && rs[0] <= cfg.sogliaRischio()) {
          // already at the port, and safe: it waits there (held) and loads what is there
          z = all.get(0);
          held.add(tr);
        } else if (k == 0) {
          stayed++;
          continue;
        } else {
          final Route r = new Route(all.get(0), all.subList(1, k + 1));
          if (del.performMove(new MoveDescription(List.of(tr), r)).isPresent()) {
            continue;
          }
          moved++;
          held.add(tr);
          z = r.getEnd();
        }
        perPort.merge(c.port().terra.getName(), 1, Integer::sum);
        if (!z.equals(c.zone())) {
          continue;
        }
        arrived++;
        if (!carica) {
          continue;
        }
        int room = tr.getUnitAttachment().getTransportCapacity();
        final List<Unit> on = new ArrayList<>();
        final List<Porto> here = new ArrayList<>(List.of(c.port()));
        ports.stream().filter(p -> p != c.port() && p.zone.contains(z)).forEach(here::add);
        for (final Porto p : here) {
          for (final Unit u : new ArrayList<>(p.truppe)) {
            final int cost = u.getUnitAttachment().getTransportCost();
            if (cost > room
                || !p.terra.getUnits().contains(u)
                || Matches.unitIsBeingTransported().test(u)) {
              continue;
            }
            if (del.performMove(
                    new MoveDescription(List.of(u), new Route(p.terra, z), Map.of(u, tr)))
                .isEmpty()) {
              room -= cost;
              on.add(u);
              p.truppe.remove(u);
            }
          }
        }
        if (on.isEmpty()) {
          emptyAt.merge(z.getName(), 1, Integer::sum);
        }
        if (!on.isEmpty()) {
          held.addAll(on);
          loadedNow.add(tr);
          loadedUnits += on.size();
        }
      }
      final JsonObject row = new JsonObject();
      row.addProperty("trasporti_vuoti", empty.size());
      row.addProperty("porti", ports.size());
      row.addProperty("prenotati", booked.size());
      row.addProperty("mossi", moved);
      row.addProperty("arrivati_al_porto", arrived);
      row.addProperty("fermi", stayed);
      row.addProperty("tappa_rischiosa", risky);
      final int counted = ForzaStabile.guardieComprate(data, player).size();
      if (counted > 0) {
        row.addProperty("navi_comprate_contate", counted);
        final JsonObject rj = new JsonObject();
        ForzaStabile.portoGuardie(data).stream()
            .filter(risk::containsKey)
            .forEach(z -> rj.addProperty(z.getName(), AlleatiR5.round1(risk.get(z))));
        row.add("rischio_porto", rj);
      }
      row.addProperty("caricati", loadedNow.size());
      row.addProperty("unita_caricate", loadedUnits);
      row.addProperty("carica", carica);
      final JsonObject pp = new JsonObject();
      perPort.forEach(pp::addProperty);
      row.add("verso", pp);
      // the check of the fix: transports that arrived and stay empty, per sea zone
      final JsonObject ea = new JsonObject();
      emptyAt.forEach(ea::addProperty);
      row.add("vuoti_al_porto", ea);
      final JsonArray left = new JsonArray();
      for (final Porto p : ports) {
        if (!p.truppe.isEmpty() || p.fabbrica) {
          final JsonObject o = new JsonObject();
          o.addProperty("porto", p.terra.getName());
          o.addProperty("truppe", p.truppe.size());
          o.addProperty("fabbrica", p.fabbrica);
          left.add(o);
        }
      }
      row.add("porti_dopo", left);
      IndicazioniP6.registra(
          data,
          player,
          TIPO,
          "SPOLA_TURNO",
          "i trasporti vuoti tornano verso il porto piu' vicino che li riempie, fermandosi solo in"
              + " zone sicure",
          row);
    } catch (final RuntimeException e) {
      ProLogger.warn("Pro+ spola failed: " + e);
      final JsonObject row = new JsonObject();
      row.addProperty("errore", String.valueOf(e));
      IndicazioniP6.registra(
          data, player, TIPO, "SPOLA_ERRORE", "la spola del turno e' saltata per un errore", row);
    }
    return loadedNow;
  }

  /** The ports of the turn (see the class). */
  private static List<Porto> porti(
      final ProData proData,
      final ProOddsCalculator calc,
      final Set<Unit> held,
      final Predicate<Territory> free,
      final Config cfg) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Map<Territory, List<Unit>> waiting = CatenaSbarchi.porti(data, player, held);
    CatenaSbarchi.guardia(proData, calc, waiting);
    // the home factories on the coast count also without troops
    for (final Territory t : data.getMap().getTerritories()) {
      if (!t.isWater()
          && t.isOwnedBy(player)
          && ProMatches.territoryHasInfraFactoryAndIsLand().test(t)
          && !data.getMap().getNeighbors(t, Matches.territoryIsWater()).isEmpty()
          && data.getMap().getNeighbors(t, Matches.territoryIsLand()).stream()
              .noneMatch(n -> SbarcoConcentrato.bersaglioValido(player, n))) {
        waiting.putIfAbsent(t, new ArrayList<>());
      }
    }
    final boolean onlyHome = cfg.soloPatriaConOrchestratore() && FronteOvest.attivo(data, player);
    final List<Porto> out = new ArrayList<>();
    for (final var e : waiting.entrySet()) {
      final Territory t = e.getKey();
      final boolean factory =
          t.isOwnedBy(player) && ProMatches.territoryHasInfraFactoryAndIsLand().test(t);
      if (onlyHome && !factory) {
        continue;
      }
      final List<Territory> zones =
          data.getMap().getNeighbors(t, Matches.territoryIsWater()).stream()
              .filter(free)
              .sorted(Comparator.comparing(Territory::getName))
              .toList();
      if (zones.isEmpty()) {
        continue;
      }
      int cost = 0;
      for (final Unit u : e.getValue()) {
        cost += u.getUnitAttachment().getTransportCost();
      }
      final int production =
          factory
              ? TerritoryAttachment.get(t).map(TerritoryAttachment::getProduction).orElse(0)
              : 0;
      out.add(
          new Porto(
              t,
              new ArrayList<>(e.getValue()),
              zones,
              factory,
              caricoLibero(0, factory, production),
              cost));
    }
    out.sort(Comparator.comparing(p -> p.terra.getName()));
    return out;
  }

  /**
   * The win % of the realistic enemy attack on each zone against an empty transport and the own and
   * allied ships covering it there (0: no attack).
   */
  static Map<Territory, Double> rischi(
      final ProData proData, final ProOddsCalculator calc, final Set<Territory> zones) {
    return rischi(proData, calc, zones, List.of());
  }

  /** The same for ships that stop there together; empty: one transport of the player. */
  static Map<Territory, Double> rischi(
      final ProData proData,
      final ProOddsCalculator calc,
      final Set<Territory> zones,
      final List<Unit> gruppo) {
    final Map<Territory, Double> out = new HashMap<>();
    if (zones.isEmpty()) {
      return out;
    }
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Set<GamePlayer> enemies = new LinkedHashSet<>();
    for (final GamePlayer p : data.getPlayerList().getPlayers()) {
      if (!p.equals(player) && player.isAtWar(p)) {
        enemies.add(p);
      }
    }
    final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
    tm.populateEnemyAttackOptionsOfEveryEnemy(zones, zones);
    final Unit sample = ForzaSbarco.trasporti(data, player).stream().findFirst().orElse(null);
    // SPOLA E NAVI COMPRATE: the guards bought this turn will be in the home port when the enemy
    // moves (switch off: none)
    final List<Unit> bought = ForzaStabile.guardieComprate(data, player);
    final Set<Territory> home = bought.isEmpty() ? Set.of() : ForzaStabile.portoGuardie(data);
    for (final Territory z : zones) {
      final List<Unit> att = ForzaSbarco.minaccia(tm, z, enemies);
      if (att.isEmpty()) {
        out.put(z, 0.0);
        continue;
      }
      final Set<Unit> def = new LinkedHashSet<>(gruppo);
      def.addAll(difensori(player, gruppo.isEmpty() ? sample : null, z));
      if (home.contains(z)) {
        def.addAll(bought);
      }
      out.put(z, ForzaSbarco.vittoria(proData, calc, z, att, new ArrayList<>(def)));
    }
    return out;
  }

  /**
   * The transport that stops in {@code zone} and the own and allied ships there, each once (fix of
   * 23/12: when {@code sample} was already in the zone it counted twice, the battle calculator
   * refused the list and the whole shuttle of the turn was lost).
   */
  static List<Unit> difensori(
      final GamePlayer player, @Nullable final Unit sample, final Territory zone) {
    final Set<Unit> def = new LinkedHashSet<>();
    if (sample != null) {
      def.add(sample);
    }
    for (final Unit u : zone.getUnits()) {
      if (player.isAllied(u.getOwner())
          && Matches.unitIsSea().test(u)
          && ForzaSbarco.copre(u.getUnitAttachment())) {
        def.add(u);
      }
    }
    return new ArrayList<>(def);
  }

  private static Map<Unit, Territory> posizioni(final GameState data, final List<Unit> us) {
    final Set<Unit> wanted = new LinkedHashSet<>(us);
    final Map<Unit, Territory> out = new HashMap<>();
    for (final Territory t : data.getMap().getTerritories()) {
      for (final Unit u : t.getUnits()) {
        if (wanted.contains(u)) {
          out.put(u, t);
        }
      }
    }
    return out;
  }
}
