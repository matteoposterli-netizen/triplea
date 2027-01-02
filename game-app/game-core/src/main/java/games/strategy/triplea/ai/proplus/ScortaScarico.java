package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.data.ProBattleResult;
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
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
import java.util.Set;
import java.util.function.ToDoubleBiFunction;
import java.util.stream.Collectors;
import javax.annotation.Nullable;

/**
 * SCORTA DOPO LO SCARICO (29/12, Matteo): the transports that unloaded stay in their zone until the
 * next turn, and Hard sends the free warships elsewhere when they cannot hold that zone for sure;
 * one plane then sinks them all. With {@code scorta_scarico} on, the free warships wait for the end
 * of Hard's non-combat move, then go where the loss the enemy is expected to inflict falls most
 * (the escort's own loss included); the others go back to Hard. Switch off: nothing.
 *
 * <p>{@code scorta_scarico_usa} (2/1, Matteo): the same for the American transports, empty ones
 * included. There most warships are held by the landing's rules, so they are counted too: one
 * leaves its zone only if the total expected loss, cargo included, falls; those left never go to
 * Hard.
 */
final class ScortaScarico {
  private ScortaScarico() {}

  static final String RESOURCE = "proplus/strategia/scorta-scarico.json";
  static final String TIPO = "scorta_scarico";

  record Config(
      Set<String> nazioni, Set<String> nazioniVuoti, List<Double> quote, double guadagnoMinimo) {
    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = ScortaScarico.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          final JsonObject o =
              JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                  .getAsJsonObject();
          final JsonObject p = o.getAsJsonObject("parametri");
          final List<Double> shares = new ArrayList<>();
          p.getAsJsonObject("quote_minaccia")
              .getAsJsonArray("valore")
              .forEach(e -> shares.add(e.getAsDouble()));
          cache =
              new Config(
                  nomi(o, "nazioni"),
                  nomi(o, "nazioni_vuoti"),
                  List.copyOf(shares),
                  p.getAsJsonObject("guadagno_minimo").get("valore").getAsDouble());
        } catch (final IOException e) {
          throw new IllegalStateException("File di scorta_scarico non valido: " + e, e);
        }
      }
      return cache;
    }

    private static Set<String> nomi(final JsonObject o, final String key) {
      final Set<String> out = new LinkedHashSet<>();
      o.getAsJsonObject(key).getAsJsonArray("valore").forEach(e -> out.add(e.getAsString()));
      return Set.copyOf(out);
    }
  }

  static boolean attiva(@Nullable final GameState data, @Nullable final GamePlayer player) {
    return data != null
        && player != null
        && ((Config.get().nazioni().contains(player.getName())
                && TrasportiUsa.acceso(data, player, StrategaInterruttori.SCORTA_SCARICO))
            || ancheVuoti(data, player));
  }

  /** The empty transports count too, and the warships held by other rules cover them. */
  static boolean ancheVuoti(final GameState data, final GamePlayer player) {
    return Config.get().nazioniVuoti().contains(player.getName())
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.SCORTA_SCARICO_USA);
  }

  // ============================================================================ pure rules

  /** One in every {@code 1 / share} of the enemy's units in reach, at least one (pure). */
  static <T> List<T> quota(final List<T> all, final double share) {
    final List<T> out = new ArrayList<>();
    for (int i = 0; i < all.size(); i++) {
      if (Math.floor((i + 1) * share + 1e-9) > Math.floor(i * share + 1e-9)) {
        out.add(all.get(i));
      }
    }
    return out.isEmpty() && !all.isEmpty() ? List.of(all.get(0)) : out;
  }

  /**
   * Where each ship goes (pure): {@code reach} the zones each ship can be in, {@code from} where it
   * is, {@code loss} the expected loss of a zone with those of the ships in it. One move at a time,
   * a single ship or every free ship into one zone, the one that lowers the sum most; none that
   * lowers it by less than {@code minimo}. A ship that adds nothing to its zone is left out.
   */
  static <S, Z> Map<S, Z> assegna(
      final Map<S, Z> from,
      final Map<S, Set<Z>> reach,
      final Set<Z> targets,
      final ToDoubleBiFunction<Z, Set<S>> loss,
      final double minimo) {
    final Map<S, Z> at = new LinkedHashMap<>(from);
    final Map<S, Z> out = new LinkedHashMap<>();
    while (true) {
      Map<S, Z> best = Map.of();
      double bestGain = minimo - 1e-9;
      for (final Z z : targets) {
        final List<S> free =
            reach.keySet().stream()
                .filter(s -> !out.containsKey(s) && reach.get(s).contains(z))
                .toList();
        final List<List<S>> groups = new ArrayList<>(free.stream().map(List::of).toList());
        if (free.size() > 1) {
          groups.add(free);
        }
        for (final List<S> g : groups) {
          final double gain = guadagno(at, g, z, loss);
          if (gain > bestGain) {
            bestGain = gain;
            best = new LinkedHashMap<>();
            for (final S s : g) {
              best.put(s, z);
            }
          }
        }
      }
      if (best.isEmpty()) {
        break;
      }
      at.putAll(best);
      out.putAll(best);
    }
    // the ships of a group that are not needed go back where they were
    for (final S s : List.copyOf(out.keySet())) {
      final Z home = from.get(s);
      if (!home.equals(out.get(s)) && guadagno(at, List.of(s), home, loss) >= -1e-9) {
        at.put(s, home);
        out.remove(s);
      }
    }
    return out;
  }

  /** How much the total loss falls when {@code g} goes to {@code z}. */
  private static <S, Z> double guadagno(
      final Map<S, Z> at, final List<S> g, final Z z, final ToDoubleBiFunction<Z, Set<S>> loss) {
    final Map<S, Z> after = new LinkedHashMap<>(at);
    g.forEach(s -> after.put(s, z));
    final Set<Z> zones = new LinkedHashSet<>(g.stream().map(at::get).toList());
    zones.add(z);
    double gain = 0;
    for (final Z x : zones) {
      gain += loss.applyAsDouble(x, in(at, x)) - loss.applyAsDouble(x, in(after, x));
    }
    if (zones.size() == 1) {
      // already there: what the ships are worth where they stand
      final Set<S> without = new LinkedHashSet<>(in(at, z));
      g.forEach(without::remove);
      gain = loss.applyAsDouble(z, without) - loss.applyAsDouble(z, in(at, z));
    }
    return gain;
  }

  private static <S, Z> Set<S> in(final Map<S, Z> at, final Z z) {
    return at.entrySet().stream()
        .filter(e -> e.getValue().equals(z))
        .map(Map.Entry::getKey)
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  // ============================================================================ the turn

  private static boolean nave(final Unit u) {
    return Matches.unitIsSea().test(u)
        && !Matches.unitIsSeaTransport().test(u)
        && !Matches.unitIsCarrier().test(u)
        && !Matches.unitCanEvade().test(u)
        && u.getUnitAttachment().getDefense(u.getOwner()) > 0;
  }

  /**
   * Before Hard's non-combat move: the free warships that can reach a zone where an own transport
   * unloaded or can still unload this turn. Hard does not move them.
   */
  static Set<Unit> riserva(final ProData proData, final Set<Unit> held) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final boolean empties = ancheVuoti(data, player);
    final Set<Territory> zones = new LinkedHashSet<>();
    for (final Unit tr : ForzaSbarco.trasporti(data, player)) {
      final Territory at = proData.getUnitTerritory(tr);
      if (at == null || !at.isWater()) {
        continue;
      }
      if (!tr.getUnloaded().isEmpty()) {
        zones.add(at);
      } else if (empties || !tr.getTransporting().isEmpty() || puoCaricare(data, player, at)) {
        zones.addAll(
            SbarcoConcentrato.distanze(
                    data,
                    List.of(at),
                    tr.getMovementLeft().intValue(),
                    SbarcoConcentrato.libera(player))
                .keySet());
      }
    }
    // SCORTA CARICHI: and those that can cover the empty American ones afterwards (switch off:
    // none)
    zones.addAll(SbarcoComune.zoneVuoti(data, player).keySet());
    final Set<Unit> out = new LinkedHashSet<>();
    for (final Territory t : data.getMap().getTerritories()) {
      if (!t.isWater()) {
        continue;
      }
      final Map<Integer, Set<Territory>> reach = new HashMap<>();
      for (final Unit u : t.getMatches(Matches.unitIsOwnedBy(player))) {
        if (nave(u)
            && (empties || !held.contains(u))
            && u.getMovementLeft().intValue() > 0
            && reach
                .computeIfAbsent(u.getMovementLeft().intValue(), m -> portata(data, player, t, m))
                .stream()
                .anyMatch(zones::contains)) {
          out.add(u);
        }
      }
    }
    return out;
  }

  private static boolean puoCaricare(
      final GameState data, final GamePlayer player, final Territory zone) {
    return data.getMap().getNeighbors(zone, Matches.territoryIsLand()).stream()
        .anyMatch(
            t ->
                t.anyUnitsMatch(
                    Matches.unitIsOwnedBy(player)
                        .and(Matches.unitCanBeTransported())
                        .and(Matches.unitHasMovementLeft())));
  }

  private static Set<Territory> portata(
      final GameState data, final GamePlayer player, final Territory from, final int moves) {
    return SbarcoConcentrato.distanze(data, List.of(from), moves, SbarcoConcentrato.libera(player))
        .keySet();
  }

  /** After Hard's move: the ships of {@code reserve} cover; returns those that Hard gets back. */
  static Set<Unit> copri(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final Set<Unit> reserve) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Config cfg = Config.get();
    final Map<Unit, Territory> from = new LinkedHashMap<>();
    for (final Unit u : reserve) {
      final Territory t = proData.getUnitTerritory(u);
      if (t != null && t.isWater()) {
        from.put(u, t);
      }
    }
    final Set<Territory> targets = new LinkedHashSet<>();
    for (final Unit tr : ForzaSbarco.trasporti(data, player)) {
      final Territory t = proData.getUnitTerritory(tr);
      if (t != null && t.isWater()) {
        targets.add(t);
      }
    }
    final boolean loadedFirst =
        ancheVuoti(data, player) || SbarcoComune.caricatiPrima(data, player);
    if (from.isEmpty() || targets.isEmpty()) {
      final Set<Unit> rest = new LinkedHashSet<>(from.keySet());
      if (loadedFirst) {
        rest.removeAll(SbarcoComune.copriVuoti(proData, calc, del, rest));
      }
      return rest;
    }
    final Map<Unit, Set<Territory>> reach = new LinkedHashMap<>();
    from.forEach(
        (u, t) -> {
          final Set<Territory> r =
              new LinkedHashSet<>(portata(data, player, t, u.getMovementLeft().intValue()));
          r.add(t);
          r.retainAll(targets);
          if (!r.isEmpty()) {
            reach.put(u, r);
          }
        });
    final Set<Territory> all = new LinkedHashSet<>(targets);
    all.addAll(from.values());
    final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
    tm.populateEnemyAttackOptionsOfEveryEnemy(all, all);
    final Map<Territory, List<List<Unit>>> threat = new HashMap<>();
    for (final Territory z : all) {
      threat.put(z, minacce(data, player, tm, z));
    }
    final Map<String, Double> memo = new HashMap<>();
    final ToDoubleBiFunction<Territory, Set<Unit>> loss =
        (z, ships) ->
            memo.computeIfAbsent(
                z.getName()
                    + ships.stream()
                        .map(u -> u.getType().getName() + u.getHits())
                        .sorted()
                        .toList(),
                k ->
                    perdita(
                        proData,
                        calc,
                        z,
                        threat.get(z),
                        difensori(data, player, z, from, ships),
                        loadedFirst ? carico(proData, z) : 0));
    final Map<Unit, Territory> plan = assegna(from, reach, targets, loss, cfg.guadagnoMinimo());

    final Set<Unit> used = new LinkedHashSet<>();
    final JsonArray rows = new JsonArray();
    for (final Territory z : targets) {
      final List<Unit> go =
          plan.entrySet().stream()
              .filter(e -> e.getValue().equals(z))
              .map(Map.Entry::getKey)
              .toList();
      final List<Unit> arrived =
          go.isEmpty() ? List.of() : SbarcoConcentrato.muovi(data, player, del, go, z);
      used.addAll(arrived);
      final Set<Unit> before = in(from, z);
      final Set<Unit> stay = new LinkedHashSet<>(before);
      stay.removeIf(u -> plan.containsKey(u) && !plan.get(u).equals(z));
      stay.addAll(arrived);
      final JsonObject row = new JsonObject();
      row.addProperty("zona", z.getName());
      row.addProperty(
          "trasporti",
          z.getMatches(Matches.unitIsOwnedBy(player).and(Matches.unitIsSeaTransport())).size());
      if (loadedFirst) {
        row.addProperty("carico_a_bordo", carico(proData, z));
      }
      row.addProperty("minaccia", threat.get(z).stream().mapToInt(List::size).max().orElse(0));
      row.addProperty("perdita_prima", AlleatiR5.round1(loss.applyAsDouble(z, before)));
      row.addProperty("perdita_dopo", AlleatiR5.round1(loss.applyAsDouble(z, stay)));
      row.add("navi", TrasportiProtetti.perTipo(arrived));
      rows.add(row);
    }
    final Set<Unit> back = new LinkedHashSet<>(from.keySet());
    back.removeAll(used);
    final JsonObject o = new JsonObject();
    o.add("zone", rows);
    o.add("navi_libere", TrasportiProtetti.perTipo(List.copyOf(from.keySet())));
    o.addProperty("navi_in_scorta", used.size());
    o.addProperty("navi_rese", back.size());
    IndicazioniP6.registra(
        data,
        player,
        TIPO,
        used.isEmpty() ? "SCORTA_SCARICO_NESSUNA" : "SCORTA_SCARICO",
        used.isEmpty()
            ? "nessuna nave libera riduce la perdita attesa dei trasporti"
            : "le navi libere restano con i trasporti dove la perdita attesa cala di piu'",
        o);
    if (loadedFirst) {
      back.removeAll(SbarcoComune.copriVuoti(proData, calc, del, back));
    }
    return back;
  }

  /** The ships and planes of each enemy in reach of {@code z}, ordered by type. */
  private static List<List<Unit>> minacce(
      final GameData data,
      final GamePlayer player,
      final ProTerritoryManager tm,
      final Territory z) {
    final List<List<Unit>> out = new ArrayList<>();
    for (final GamePlayer enemy : data.getPlayerList().getPlayers()) {
      if (!player.isAtWar(enemy)) {
        continue;
      }
      final List<Unit> units =
          ForzaSbarco.minaccia(tm, z, Set.of(enemy)).stream()
              .filter(Matches.unitIsSea().or(Matches.unitIsAir()))
              .filter(Matches.unitIsSeaTransport().negate())
              .sorted(
                  Comparator.comparing((Unit u) -> u.getType().getName())
                      .thenComparing(u -> u.getId().toString()))
              .toList();
      if (!units.isEmpty()) {
        out.add(units);
      }
    }
    return out;
  }

  /** The allied units in {@code z} with {@code ships} instead of the free ships there now. */
  private static List<Unit> difensori(
      final GameState data,
      final GamePlayer player,
      final Territory z,
      final Map<Unit, Territory> free,
      final Collection<Unit> ships) {
    final Set<Unit> out =
        new LinkedHashSet<>(
            z.getMatches(
                Matches.isUnitAllied(player).and(Matches.unitIsSea().or(Matches.unitIsAir()))));
    out.removeAll(free.keySet());
    out.addAll(ships);
    if (!out.isEmpty()) {
      out.addAll(AlleatiR5.scramble(data, player, z));
    }
    return List.copyOf(out);
  }

  /** The value of the own troops on board in {@code z}: lost with their transports. */
  private static double carico(final ProData proData, final Territory z) {
    return PonteRegnoUnito.tuv(
        proData,
        z
            .getMatches(
                Matches.unitIsOwnedBy(proData.getPlayer()).and(Matches.unitIsSeaTransport()))
            .stream()
            .flatMap(t -> t.getTransporting().stream())
            .toList());
  }

  /** The TUV the worst enemy is expected to gain in {@code z}: the mean over the shares. */
  private static double perdita(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory z,
      final List<List<Unit>> threats,
      final List<Unit> def,
      final double cargo) {
    if (def.isEmpty()) {
      return 0;
    }
    double worst = 0;
    for (final List<Unit> all : threats) {
      double sum = 0;
      for (final double share : Config.get().quote()) {
        final ProBattleResult r =
            calc.calculateBattleResults(proData, z, quota(all, share), def, List.of());
        sum += Math.max(0, r.getTuvSwing()) + cargo * r.getWinPercentage() / 100;
      }
      worst = Math.max(worst, sum / Config.get().quote().size());
    }
    return worst;
  }
}
