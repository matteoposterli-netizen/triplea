package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.data.ProBattleResult;
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.UndoableMove;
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
 * included. There the warships have already sailed with the convoy when the transports are in their
 * last zone, so after every other move {@link #ridistribuisci} calls back those whose move can be
 * undone: one changes zone only if the total expected loss, cargo included, falls.
 */
final class ScortaScarico {
  private ScortaScarico() {}

  static final String RESOURCE = "proplus/strategia/scorta-scarico.json";
  static final String TIPO = "scorta_scarico";

  record Config(
      Set<String> nazioni,
      Set<String> nazioniVuoti,
      List<Double> quote,
      double pesoSingolo,
      double guadagnoMinimo) {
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
                  p.getAsJsonObject("peso_attacco_singolo").get("valore").getAsDouble(),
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
    final Set<Territory> zones = new LinkedHashSet<>();
    for (final Unit tr : ForzaSbarco.trasporti(data, player)) {
      final Territory at = proData.getUnitTerritory(tr);
      if (at == null || !at.isWater()) {
        continue;
      }
      if (!tr.getUnloaded().isEmpty()) {
        zones.add(at);
      } else if (!tr.getTransporting().isEmpty() || puoCaricare(data, player, at)) {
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
            && !held.contains(u)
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
    final boolean loadedFirst = SbarcoComune.caricatiPrima(data, player);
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
                        loadedFirst ? carico(proData, z) : 0,
                        false));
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
      row.addProperty(
          "navi_in_portata", reach.values().stream().filter(zs -> zs.contains(z)).count());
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

  /** A warship after all the moves: where it is, where it started, the one move it made. */
  private record Nave(Territory at, Territory start, int movement, @Nullable UndoableMove move) {}

  /**
   * After every other non-combat move: the American warships, moved this turn or not, go where the
   * total expected loss falls most. The guards of the home port stay.
   */
  static void ridistribuisci(
      final ProData proData, final ProOddsCalculator calc, final IMoveDelegate del) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Set<Territory> targets = new LinkedHashSet<>();
    for (final Unit tr : ForzaSbarco.trasporti(data, player)) {
      final Territory t = proData.getUnitTerritory(tr);
      if (t != null && t.isWater()) {
        targets.add(t);
      }
    }
    final Map<Unit, Nave> ships = navi(proData, del);
    if (targets.isEmpty() || ships.isEmpty()) {
      return;
    }
    final Map<Unit, Territory> from = new LinkedHashMap<>();
    final Map<Unit, Set<Territory>> reach = new LinkedHashMap<>();
    ships.forEach(
        (u, n) -> {
          from.put(u, n.at());
          final Set<Territory> zs =
              new LinkedHashSet<>(portata(data, player, n.start(), n.movement()));
          zs.add(n.at());
          zs.retainAll(targets);
          if (!zs.isEmpty()) {
            reach.put(u, zs);
          }
        });
    final Set<Territory> all = new LinkedHashSet<>(targets);
    all.addAll(from.values());
    final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
    tm.populateEnemyAttackOptionsOfEveryEnemy(all, all);
    final Map<Territory, List<List<Unit>>> threat = new HashMap<>();
    all.forEach(z -> threat.put(z, minacce(data, player, tm, z)));
    final Map<String, Double> memo = new HashMap<>();
    final ToDoubleBiFunction<Territory, Set<Unit>> loss =
        (z, in) ->
            memo.computeIfAbsent(
                z.getName()
                    + in.stream().map(u -> u.getType().getName() + u.getHits()).sorted().toList(),
                k ->
                    perdita(
                        proData,
                        calc,
                        z,
                        threat.get(z),
                        difensori(data, player, z, from, in),
                        carico(proData, z),
                        true));
    final Map<Unit, Territory> plan =
        assegna(from, reach, targets, loss, Config.get().guadagnoMinimo());
    plan.entrySet().removeIf(e -> e.getValue().equals(from.get(e.getKey())));
    final Map<Unit, Territory> at = new LinkedHashMap<>(from);
    final int recalled = esegui(data, player, del, ships, plan, at);

    final JsonArray rows = new JsonArray();
    for (final Territory z : all) {
      final double before = loss.applyAsDouble(z, in(from, z));
      final double after = loss.applyAsDouble(z, in(at, z));
      if (before <= 0 && after <= 0) {
        continue;
      }
      final JsonObject row = new JsonObject();
      row.addProperty("zona", z.getName());
      row.addProperty(
          "trasporti",
          z.getMatches(Matches.unitIsOwnedBy(player).and(Matches.unitIsSeaTransport())).size());
      row.addProperty("carico_a_bordo", carico(proData, z));
      row.addProperty("minaccia", threat.get(z).stream().mapToInt(List::size).max().orElse(0));
      row.addProperty("perdita_prima", AlleatiR5.round1(before));
      row.addProperty("perdita_dopo", AlleatiR5.round1(after));
      row.add("navi_prima", TrasportiProtetti.perTipo(List.copyOf(in(from, z))));
      row.add("navi", TrasportiProtetti.perTipo(List.copyOf(in(at, z))));
      row.addProperty(
          "navi_in_portata", reach.values().stream().filter(zs -> zs.contains(z)).count());
      rows.add(row);
    }
    final long changed =
        at.entrySet().stream().filter(e -> !e.getValue().equals(from.get(e.getKey()))).count();
    final JsonObject o = new JsonObject();
    o.add("zone", rows);
    o.add("navi_libere", TrasportiProtetti.perTipo(List.copyOf(from.keySet())));
    o.addProperty("navi_in_scorta", changed);
    o.addProperty("navi_rese", 0);
    o.addProperty("navi_previste", plan.size());
    o.addProperty("mosse_annullate", recalled);
    IndicazioniP6.registra(
        data,
        player,
        TIPO,
        changed == 0 ? "SCORTA_SCARICO_NESSUNA" : "SCORTA_SCARICO",
        changed == 0
            ? "nessuna nave libera riduce la perdita attesa dei trasporti"
            : "le navi libere restano con i trasporti dove la perdita attesa cala di piu'",
        o);
  }

  /** The warships that can still change zone: one move that can be undone, or none. */
  private static Map<Unit, Nave> navi(final ProData proData, final IMoveDelegate del) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final List<UndoableMove> moves = del.getMovesMade();
    final Set<Unit> guards = new LinkedHashSet<>(ForzaStabile.guardiaPorto(data, player));
    final Map<Unit, Nave> out = new LinkedHashMap<>();
    for (final Territory t : data.getMap().getTerritories()) {
      if (!t.isWater()) {
        continue;
      }
      for (final Unit u : t.getMatches(Matches.unitIsOwnedBy(player))) {
        if (!nave(u) || guards.contains(u)) {
          continue;
        }
        final List<UndoableMove> mine =
            moves.stream().filter(m -> m.getUnits().contains(u)).toList();
        final int left = u.getMovementLeft().intValue();
        if (mine.isEmpty()) {
          out.put(u, new Nave(t, t, left, null));
        } else if (mine.size() == 1
            && mine.get(0).getCanUndo()
            && mine.get(0).getUnits().stream()
                .allMatch(
                    x -> Matches.unitIsSea().test(x) && !Matches.unitIsSeaTransport().test(x))) {
          final var route = mine.get(0).getRoute();
          out.put(u, new Nave(t, route.getStart(), left + route.numberOfSteps(), mine.get(0)));
        }
      }
    }
    return out;
  }

  /** Moves the ships of {@code plan}; {@code at} says where each one is at the end. */
  private static int esegui(
      final GameData data,
      final GamePlayer player,
      final IMoveDelegate del,
      final Map<Unit, Nave> ships,
      final Map<Unit, Territory> plan,
      final Map<Unit, Territory> at) {
    int undone = 0;
    final Set<UndoableMove> moves = new LinkedHashSet<>();
    plan.keySet().stream()
        .map(u -> ships.get(u).move())
        .filter(java.util.Objects::nonNull)
        .forEach(moves::add);
    final Set<Unit> stuck = new LinkedHashSet<>();
    for (final UndoableMove m : moves) {
      final List<Unit> units = List.copyOf(m.getUnits());
      final int index = del.getMovesMade().indexOf(m);
      if (index < 0 || del.undoMove(index) != null) {
        stuck.addAll(units);
        continue;
      }
      undone++;
      // the others of the same move sail again as before
      final List<Unit> rest = units.stream().filter(u -> !plan.containsKey(u)).toList();
      if (!rest.isEmpty()) {
        del.performMove(new MoveDescription(rest, m.getRoute()));
      }
    }
    final Map<Territory, List<Unit>> byZone = new LinkedHashMap<>();
    plan.forEach(
        (u, z) -> {
          if (!stuck.contains(u)) {
            byZone.computeIfAbsent(z, k -> new ArrayList<>()).add(u);
          }
        });
    byZone.forEach(
        (z, units) -> {
          final List<Unit> arrived = SbarcoConcentrato.muovi(data, player, del, units, z);
          arrived.forEach(u -> at.put(u, z));
          for (final Unit u : units) {
            final Nave n = ships.get(u);
            if (!arrived.contains(u) && n.move() != null) {
              del.performMove(new MoveDescription(List.of(u), n.move().getRoute()));
            }
          }
        });
    return undone;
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
      final double cargo,
      final boolean oneOrAll) {
    if (def.isEmpty()) {
      return 0;
    }
    if (oneOrAll) {
      // one unit most of the times, seldom everything: two small ships stop the first
      final double one = Config.get().pesoSingolo();
      double most = 0;
      for (final List<Unit> all : threats) {
        final double alone = attacco(proData, calc, z, List.of(piuForte(all)), def, cargo);
        final double together = attacco(proData, calc, z, all, def, cargo);
        most = Math.max(most, one * alone + (1 - one) * together);
      }
      return most;
    }
    double worst = 0;
    for (final List<Unit> all : threats) {
      double sum = 0;
      for (final double share : Config.get().quote()) {
        sum += attacco(proData, calc, z, quota(all, share), def, cargo);
      }
      worst = Math.max(worst, sum / Config.get().quote().size());
    }
    return worst;
  }

  private static double attacco(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory z,
      final List<Unit> att,
      final List<Unit> def,
      final double cargo) {
    final ProBattleResult r = calc.calculateBattleResults(proData, z, att, def, List.of());
    return Math.max(0, r.getTuvSwing()) + cargo * r.getWinPercentage() / 100;
  }

  private static Unit piuForte(final List<Unit> units) {
    return units.stream()
        .max(Comparator.comparingInt(u -> u.getUnitAttachment().getAttack(u.getOwner())))
        .orElseThrow();
  }
}
