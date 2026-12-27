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
import games.strategy.triplea.ai.pro.data.ProBattleResult;
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.ai.pro.util.ProUtils;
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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * AVANZATA IN MASSA (24/12, Matteo), switch {@code avanzata_massa}, off, in no box, data {@value
 * #RESOURCE}: the landed force moves on all together.
 *
 * <ol>
 *   <li><b>Attack</b> (combat move, before the garrisons are decided and before Hard): every own
 *       land unit that reaches the target, less a small guard in each territory left, with the
 *       planes that can come back. Only when the force wins and what is left of it holds the place,
 *       or taking it back costs the enemy enough; the ally that moves right after counts in the
 *       hold, with the troops that can join.
 *   <li><b>Follow</b> (non-combat move): the units left behind join the force that has advanced,
 *       the ally's too, when it does not hold alone and does with them.
 * </ol>
 */
public final class AvanzataMassa {
  private AvanzataMassa() {}

  public static final String RESOURCE = "proplus/strategia/avanzata-massa.json";
  static final String TIPO = "avanzata_massa";

  record Config(
      List<String> nazioni,
      double sogliaVittoria,
      double sogliaTenuta,
      double costoMinimo,
      int forzaMinima,
      int guardia,
      int passiObiettivo,
      double valoreMinimo,
      int massimo) {

    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = AvanzataMassa.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          cache =
              parse(
                  JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                      .getAsJsonObject());
        } catch (final IOException e) {
          throw new IllegalStateException("File di avanzata_massa non valido: " + e, e);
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
          v(p, "soglia_vittoria").getAsDouble(),
          v(p, "soglia_tenuta").getAsDouble(),
          v(p, "costo_minimo_pct").getAsDouble(),
          v(p, "forza_minima").getAsInt(),
          v(p, "guardia").getAsInt(),
          v(p, "passi_obiettivo").getAsInt(),
          v(p, "valore_minimo").getAsDouble(),
          v(p, "bersagli_massimi").getAsInt());
    }

    private static JsonElement v(final JsonObject o, final String key) {
      return o.getAsJsonObject(key).get("valore");
    }
  }

  static boolean attiva(@Nullable final GameState data, @Nullable final GamePlayer player) {
    return data != null
        && player != null
        && Config.get().nazioni().contains(player.getName())
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.AVANZATA_MASSA);
  }

  // ======================================================================== pure rules

  /** The force goes: it wins, and then holds or is dear to take back (pure). */
  static boolean avanza(
      final double vittoria, final double ripresa, final double costo, final Config c) {
    return vittoria >= c.sogliaVittoria() && regge(ripresa, costo, c);
  }

  static boolean regge(final double ripresa, final double costo, final Config c) {
    return ripresa <= c.sogliaTenuta() || costo >= c.costoMinimo();
  }

  // ======================================================================== the force

  /** Where the landed force starts from: friendly land the two nations did not own at the start. */
  private static boolean partenza(final GamePlayer player, final Territory t, final Config c) {
    return !t.isWater()
        && Matches.isTerritoryAllied(player).test(t)
        && !t.anyUnitsMatch(Matches.enemyUnit(player))
        && !diCasa(t, c);
  }

  private static boolean diCasa(final Territory t, final Config c) {
    return OriginalOwnerTracker.getOriginalOwner(t)
        .map(p -> c.nazioni().contains(p.getName()))
        .orElse(false);
  }

  /**
   * The own land units that reach {@code target} by land this turn with their route; in each
   * territory left the {@code guardia} cheapest units stay.
   */
  private static Map<Unit, Route> forza(
      final ProData proData, final Territory target, final Set<String> busy, final Config c) {
    return forza(proData, proData.getPlayer(), target, busy, c);
  }

  private static Map<Unit, Route> forza(
      final ProData proData,
      final GamePlayer player,
      final Territory target,
      final Set<String> busy,
      final Config c) {
    final GameData data = proData.getData();
    final Predicate<Territory> through =
        t ->
            t.equals(target)
                || (!t.isWater()
                    && Matches.isTerritoryAllied(player).test(t)
                    && !t.anyUnitsMatch(Matches.enemyUnit(player)));
    final Map<Unit, Route> out = new LinkedHashMap<>();
    for (final Territory from : RinforzoATerra.vicini(data, target, 2).keySet()) {
      if (!partenza(player, from, c)) {
        continue;
      }
      final List<Unit> here =
          new ArrayList<>(
              from.getMatches(
                  Matches.unitIsOwnedBy(player)
                      .and(Matches.unitIsLand())
                      .and(Matches.unitIsNotInfrastructure())));
      here.sort(
          Comparator.comparingInt((Unit u) -> proData.getUnitValueMap().getInt(u.getType()))
              .thenComparing(u -> u.getId().toString()));
      for (final Unit u : here.subList(Math.min(c.guardia(), here.size()), here.size())) {
        if (busy.contains(u.getId().toString())
            || !Matches.unitHasMovementLeft().test(u)
            || u.getWasInCombat()
            || u.getTransportedBy() != null) {
          continue;
        }
        final Optional<Route> r = data.getMap().getRouteForUnit(from, target, through, u, player);
        if (r.isPresent() && r.get().numberOfSteps() <= u.getMovementLeft().intValue()) {
          out.put(u, r.get());
        }
      }
    }
    return out;
  }

  /** The own planes on land that reach {@code target} and then a friendly territory. */
  private static Map<Unit, Route> aerei(
      final GameData data,
      final GamePlayer player,
      final Territory target,
      final Set<String> busy) {
    final Map<Unit, Route> out = new LinkedHashMap<>();
    final Predicate<Territory> land =
        t ->
            !t.isWater()
                && Matches.isTerritoryAllied(player).test(t)
                && !t.anyUnitsMatch(Matches.enemyUnit(player));
    int back = Integer.MAX_VALUE;
    final List<Territory> bases = new ArrayList<>();
    for (final Territory t : data.getMap().getTerritories()) {
      if (t.equals(target) || !land.test(t)) {
        continue;
      }
      final int d = data.getMap().getDistance(target, t, x -> !ProUtils.isNeutralLand(x));
      if (d > 0) {
        back = Math.min(back, d);
        bases.add(t);
      }
    }
    // BOMBARDIERI PRESTO: the bombers are for the factories (switch off: none kept out)
    final Set<Unit> raiders =
        BombardieriPresto.attiva(data, player)
            ? new HashSet<>(
                BombardamentoGermania.proprie(
                    data, player, LeveAlleatiForti.Config.get().bombTipo()))
            : Set.of();
    for (final Territory from : bases) {
      for (final Unit u : from.getMatches(Matches.unitIsOwnedBy(player).and(Matches.unitIsAir()))) {
        if (busy.contains(u.getId().toString())
            || raiders.contains(u)
            || u.getUnitAttachment().getAttack(player) <= 0
            || u.getWasInCombat()) {
          continue;
        }
        final Optional<Route> r =
            data.getMap().getRouteForUnit(from, target, x -> !ProUtils.isNeutralLand(x), u, player);
        if (r.isPresent() && r.get().numberOfSteps() + back <= u.getMovementLeft().intValue()) {
          out.put(u, r.get());
        }
      }
    }
    return out;
  }

  /** The value of {@code t} once taken: its own (if the enemy's) and that of the targets near. */
  private static double valore(final ProData proData, final Territory t, final Config c) {
    final GamePlayer player = proData.getPlayer();
    double v =
        SbarcoConcentrato.bersaglioValido(player, t)
            ? SbarcoConcentrato.valore(proData, player, t)
            : 0;
    // FRONTE RUSSO: the way to the eastern ally (switch off: 0)
    v += FronteRusso.premio(proData.getData(), player, t);
    for (final var e : RinforzoATerra.vicini(proData.getData(), t, c.passiObiettivo()).entrySet()) {
      if (SbarcoConcentrato.bersaglioValido(player, e.getKey())) {
        v +=
            RinforzoATerra.peso(
                SbarcoConcentrato.valore(proData, player, e.getKey()), e.getValue());
      }
    }
    return v;
  }

  /** The enemy's answer on {@code t} against {@code def}: retake % and its price %. */
  record Risposta(double ripresa, double costo, int unita) {}

  static Risposta risposta(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final Collection<Unit> def) {
    final GamePlayer player = proData.getPlayer();
    final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
    tm.populateEnemyAttackOptionsOfEveryEnemy(List.of(t), List.of(t));
    final ProTerritory max = tm.getEnemyAttackOptions().getMax(t);
    final Set<Unit> att = new LinkedHashSet<>();
    final List<Unit> bombard = new ArrayList<>();
    if (max != null) {
      att.addAll(max.getMaxUnits());
      att.addAll(max.getMaxAmphibUnits());
      // what defends the target now is beaten before
      att.removeIf(u -> !player.isAtWar(u.getOwner()) || t.getUnits().contains(u));
      max.getMaxBombardUnits().stream()
          .filter(u -> player.isAtWar(u.getOwner()))
          .forEach(bombard::add);
    }
    if (att.isEmpty()) {
      return new Risposta(0, 100, 0);
    }
    if (def.isEmpty()) {
      return new Risposta(100, 0, att.size());
    }
    final List<Unit> attackers = new ArrayList<>(att);
    attackers.sort(Comparator.comparing(u -> u.getId().toString()));
    final ProBattleResult r =
        calc.calculateBattleResults(proData, t, attackers, new ArrayList<>(def), bombard);
    return new Risposta(
        r.getWinPercentage(),
        TieniTesta.costo(PonteRegnoUnito.tuv(proData, List.copyOf(def)), r.getTuvSwing()),
        att.size());
  }

  private static List<Unit> terra(final Collection<Unit> units) {
    return units.stream()
        .filter(Matches.unitIsLand().and(Matches.unitIsNotInfrastructure()))
        .toList();
  }

  /** The troops of the ally that moves right after, before the enemy, and can join {@code t}. */
  private static Set<Unit> seguaci(final ProData proData, final Territory t, final Config c) {
    final GameData data = proData.getData();
    final String next = ReteSbarchi.Config.get().rinforzo().get(proData.getPlayer().getName());
    final GamePlayer ally = next == null ? null : data.getPlayerList().getPlayerId(next);
    return attiva(data, ally) ? forza(proData, ally, t, Set.of(), c).keySet() : Set.of();
  }

  // ======================================================================== moves

  /**
   * The combat move: the mass attack of the turn, at most one. Returns the land units moved (their
   * ids stay in {@code st} until the non-combat move) and those waiting to join the ally's force.
   * Empty with the switch off. Never throws.
   */
  static Set<Unit> combattimento(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final SbarcoConcentrato.Stato st) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Set<Unit> moved = new LinkedHashSet<>();
    // moved, or waiting to join the ally
    final Set<Unit> kept = new LinkedHashSet<>();
    if (!attiva(data, player)) {
      return kept;
    }
    st.rete.avanzata.clear();
    try {
      final Config c = Config.get();
      final Set<Unit> waiting = attese(proData, calc, st, c);
      kept.addAll(waiting);
      final Set<String> busy = new LinkedHashSet<>(st.comuni);
      waiting.forEach(u -> busy.add(u.getId().toString()));
      final Map<Territory, Double> value = new LinkedHashMap<>();
      final Map<Territory, Map<Unit, Route>> forces = new LinkedHashMap<>();
      for (final Territory t : data.getMap().getTerritories()) {
        if (!SbarcoConcentrato.bersaglioValido(player, t)) {
          continue;
        }
        // FRONTE RUSSO: a smaller force without a guard (switch off: the same)
        final Config ct = FronteRusso.adatta(data, player, t, c);
        final Map<Unit, Route> f = forza(proData, t, busy, ct);
        if (f.size() < ct.forzaMinima()) {
          continue;
        }
        final double v = valore(proData, t, c);
        if (v >= c.valoreMinimo()) {
          value.put(t, v);
          forces.put(t, f);
        }
      }
      if (value.isEmpty()) {
        return kept;
      }
      final List<Territory> order = ordine(value);
      final JsonArray rows = new JsonArray();
      Territory chosen = null;
      Map<Unit, Route> go = Map.of();
      for (final Territory t : order.subList(0, Math.min(c.massimo(), order.size()))) {
        final Map<Unit, Route> all = new LinkedHashMap<>(forces.get(t));
        final int land = all.size();
        // SCORTA BOMBARDIERI: the escorts are for the raids (switch off: none kept out)
        final Set<String> planesBusy = new LinkedHashSet<>(busy);
        ScortaBombardieri.trattenute(proData).forEach(u -> planesBusy.add(u.getId().toString()));
        all.putAll(aerei(data, player, t, planesBusy));
        final List<Unit> defenders = t.getMatches(Matches.enemyUnit(player));
        final boolean empty = defenders.stream().noneMatch(Matches.unitIsNotInfrastructure());
        final ProBattleResult b =
            empty
                ? null
                : calc.calculateBattleResults(
                    proData, t, List.copyOf(all.keySet()), defenders, List.of());
        final double win = b == null ? 100 : b.getWinPercentage();
        final JsonObject o = new JsonObject();
        o.addProperty("bersaglio", t.getName());
        o.addProperty("valore", AlleatiR5.round1(value.get(t)));
        o.addProperty("unita_terra", land);
        o.addProperty("aerei", all.size() - land);
        o.addProperty(
            "difensori", defenders.stream().filter(Matches.unitIsNotInfrastructure()).count());
        o.addProperty("vittoria_pct", AlleatiR5.round1(win));
        rows.add(o);
        if (win < c.sogliaVittoria()) {
          o.addProperty("esito", "non_vince");
          continue;
        }
        final List<Unit> left = terra(b == null ? all.keySet() : b.getAverageAttackersRemaining());
        final Set<Unit> joining = seguaci(proData, t, c);
        final List<Unit> holding = new ArrayList<>(left);
        holding.addAll(joining);
        final Risposta r = risposta(proData, calc, t, holding);
        o.addProperty("restano", left.size());
        o.addProperty("alleati_che_seguono", joining.size());
        o.addProperty("unita_asse_in_portata", r.unita());
        o.addProperty("ripresa_asse", AlleatiR5.round1(r.ripresa()));
        o.addProperty("costo_nemico_pct", AlleatiR5.round1(r.costo()));
        if (!avanza(win, r.ripresa(), r.costo(), c)) {
          o.addProperty("esito", "non_regge");
          continue;
        }
        o.addProperty("esito", "avanza");
        chosen = t;
        go = all;
        break;
      }
      int planes = 0;
      for (final var e : go.entrySet()) {
        final Unit u = e.getKey();
        final Optional<String> err = del.performMove(new MoveDescription(List.of(u), e.getValue()));
        if (err.isPresent()) {
          ProLogger.warn("[Pro+] AVANZATA IN MASSA: " + u.getType().getName() + " " + err.get());
        } else if (Matches.unitIsLand().test(u)) {
          moved.add(u);
        } else {
          planes++;
        }
      }
      moved.forEach(u -> st.rete.avanzata.add(u.getId().toString()));
      final JsonObject row = new JsonObject();
      row.addProperty("bersaglio", chosen == null ? "" : chosen.getName());
      row.addProperty("unita_mosse", moved.size());
      row.addProperty("aerei_mossi", planes);
      row.add("bersagli", rows);
      IndicazioniP6.registra(
          data,
          player,
          TIPO,
          chosen == null ? "AVANZATA_RINUNCIA" : "AVANZATA_ATTACCO",
          chosen == null
              ? "la forza unita non vince o poi non regge"
              : "la forza unita vince e poi regge",
          row);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] AVANZATA IN MASSA: " + e);
    }
    kept.addAll(moved);
    return kept;
  }

  /**
   * The non-combat move: the units left behind join the force that has advanced. Returns the land
   * units that stay where they are now (Hard leaves them).
   */
  static Set<Unit> nonCombattimento(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final SbarcoConcentrato.Stato st) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Config c = Config.get();
    final Set<Unit> held = new LinkedHashSet<>();
    for (final Territory t : data.getMap().getTerritories()) {
      t.getUnits().stream()
          .filter(u -> !t.isWater() && st.rete.avanzata.contains(u.getId().toString()))
          .forEach(held::add);
    }
    final Map<Territory, Double> values = valori(proData, c);
    final Set<String> busy = new LinkedHashSet<>(st.comuni);
    busy.addAll(st.rete.avanzata);
    for (final Territory t : fronti(values, c, c.nazioni())) {
      final Seguito q = seguito(proData, calc, t, values, busy, c);
      if (q == null) {
        continue;
      }
      final Map<Unit, Route> f = q.forza();
      final Risposta alone = q.sola();
      final Risposta with = q.insieme();
      final boolean go = q.regge();
      int n = 0;
      if (go) {
        for (final var e : f.entrySet()) {
          final Optional<String> err =
              del.performMove(new MoveDescription(List.of(e.getKey()), e.getValue()));
          if (err.isPresent()) {
            ProLogger.warn("[Pro+] AVANZATA IN MASSA, segue: " + err.get());
          } else {
            n++;
            held.add(e.getKey());
            busy.add(e.getKey().getId().toString());
          }
        }
      }
      final JsonObject row = new JsonObject();
      row.addProperty("territorio", t.getName());
      row.addProperty("unita_in_arrivo", f.size());
      row.addProperty("unita_mosse", n);
      row.addProperty("ripresa_asse_prima", AlleatiR5.round1(alone.ripresa()));
      row.addProperty("ripresa_asse_dopo", AlleatiR5.round1(with.ripresa()));
      row.addProperty("costo_nemico_pct", AlleatiR5.round1(with.costo()));
      IndicazioniP6.registra(
          data,
          player,
          TIPO,
          go ? "AVANZATA_SEGUE" : "AVANZATA_NON_SEGUE",
          go
              ? "le truppe rimaste dietro raggiungono la forza avanzata"
              : "nemmeno con le truppe rimaste dietro il posto regge",
          row);
    }
    st.rete.avanzata.clear();
    return held;
  }

  /** The friendly territories outside home with troops of the two nations: their value. */
  private static Map<Territory, Double> valori(final ProData proData, final Config c) {
    final Map<Territory, Double> out = new LinkedHashMap<>();
    for (final Territory t : proData.getData().getMap().getTerritories()) {
      if (partenza(proData.getPlayer(), t, c) && truppe(t, c.nazioni()) > 0) {
        final double v = valore(proData, t, c);
        if (v > 0) {
          out.put(t, v);
        }
      }
    }
    return out;
  }

  private static long truppe(final Territory t, final List<String> nations) {
    return t.getUnits().stream()
        .filter(
            Matches.unitIsLand()
                .and(Matches.unitIsNotInfrastructure())
                .and(u -> nations.contains(u.getOwner().getName())))
        .count();
  }

  /** Where a force of {@code nations} stands in front of important targets, best first. */
  private static List<Territory> fronti(
      final Map<Territory, Double> values, final Config c, final List<String> nations) {
    final Map<Territory, Double> value = new LinkedHashMap<>();
    values.forEach(
        (t, v) -> {
          if (v >= c.valoreMinimo() && truppe(t, nations) >= c.forzaMinima()) {
            value.put(t, v);
          }
        });
    final List<Territory> order = ordine(value);
    return order.subList(0, Math.min(c.massimo(), order.size()));
  }

  /** The own troops that can join {@code t} and what the enemy's answer becomes. */
  private record Seguito(Map<Unit, Route> forza, Risposta sola, Risposta insieme, boolean regge) {}

  /** Null when nobody can join or the force there holds alone. */
  private static @Nullable Seguito seguito(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final Map<Territory, Double> values,
      final Set<String> busy,
      final Config c) {
    final Map<Unit, Route> f = forza(proData, t, busy, c);
    // only forward: from a place that is worth less
    f.values().removeIf(r -> values.getOrDefault(r.getStart(), 0.0) >= values.get(t));
    if (f.isEmpty()) {
      return null;
    }
    final List<Unit> def =
        new ArrayList<>(terra(t.getMatches(Matches.enemyUnit(proData.getPlayer()).negate())));
    final Risposta alone = risposta(proData, calc, t, def);
    if (alone.ripresa() <= c.sogliaTenuta()) {
      return null;
    }
    def.addAll(f.keySet());
    final Risposta with = risposta(proData, calc, t, def);
    return new Seguito(f, alone, with, regge(with.ripresa(), with.costo(), c));
  }

  /**
   * The troops that the ally's force moved just before needs to hold: kept out of every attack of
   * the turn (24/12: 8 of 12 places were lost when they attacked elsewhere, 0 of 14 when they
   * joined). They move in the non-combat move.
   */
  private static Set<Unit> attese(
      final ProData proData,
      final ProOddsCalculator calc,
      final SbarcoConcentrato.Stato st,
      final Config c) {
    final GamePlayer player = proData.getPlayer();
    final List<String> before =
        ReteSbarchi.Config.get().rinforzo().entrySet().stream()
            .filter(e -> e.getValue().equals(player.getName()))
            .map(Map.Entry::getKey)
            .toList();
    final Set<Unit> out = new LinkedHashSet<>();
    if (before.isEmpty()) {
      return out;
    }
    final Map<Territory, Double> values = valori(proData, c);
    final Set<String> busy = new LinkedHashSet<>(st.comuni);
    for (final Territory t : fronti(values, c, before)) {
      final Seguito q = seguito(proData, calc, t, values, busy, c);
      if (q == null || !q.regge()) {
        continue;
      }
      out.addAll(q.forza().keySet());
      q.forza().keySet().forEach(u -> busy.add(u.getId().toString()));
      final JsonObject row = new JsonObject();
      row.addProperty("territorio", t.getName());
      row.addProperty("unita_tenute", q.forza().size());
      row.addProperty("ripresa_asse_prima", AlleatiR5.round1(q.sola().ripresa()));
      row.addProperty("ripresa_asse_dopo", AlleatiR5.round1(q.insieme().ripresa()));
      IndicazioniP6.registra(
          proData.getData(),
          player,
          TIPO,
          "AVANZATA_ATTESA",
          "queste truppe servono alla forza alleata avanzata: non attaccano altrove",
          row);
    }
    return out;
  }

  private static List<Territory> ordine(final Map<Territory, Double> value) {
    final List<Territory> order = new ArrayList<>(value.keySet());
    order.sort(
        Comparator.<Territory>comparingDouble(value::get)
            .reversed()
            .thenComparing(Territory::getName));
    return order;
  }
}
