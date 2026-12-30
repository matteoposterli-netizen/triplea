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
import java.io.Serializable;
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
import java.util.function.BiFunction;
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
 *
 * <p>AVANZATA PRUDENTE (29/12), switch {@code avanzata_prudente}, off, in no box: no advance where
 * the enemy takes the place back almost surely at less than a high price, and only the ally's
 * troops that will really follow count.
 *
 * <p>PARTENZA DIFESA (29/12), switch {@code partenza_difesa}, off, in no box: {@link
 * PartenzaDifesa}.
 *
 * <p>SCAMBIO BASSO (30/12), switch {@code scambio_basso}, off, in no box: with {@code
 * partenza_difesa} the place left open may be worth two thirds of the target, not half, if the
 * target then holds.
 *
 * <p>STIMA DUE NEMICI (30/12), switch {@code stima_due_nemici}, off, in no box: the answer of the
 * enemy ({@link #risposta}) is that of every enemy nation in turn order, each against what the one
 * before has left, not that of the strongest one alone. It is never bolder than that one.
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
      int massimo,
      double ripresaCerta,
      double costoCerto,
      boolean prudente,
      boolean partenzaDifesa,
      double fattoreScambio,
      double fattoreScambioBasso,
      boolean scambioBasso) {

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
          v(p, "bersagli_massimi").getAsInt(),
          v(p, "ripresa_quasi_certa").getAsDouble(),
          v(p, "costo_minimo_ripresa_certa_pct").getAsDouble(),
          false,
          false,
          v(p, "fattore_scambio").getAsDouble(),
          v(p, "fattore_scambio_basso").getAsDouble(),
          false);
    }

    /** AVANZATA PRUDENTE: the same numbers with the stricter rule. */
    Config prudenti() {
      return con(true, partenzaDifesa, fattoreScambio, scambioBasso);
    }

    /** PARTENZA DIFESA: the same numbers, the places left are guarded. */
    Config conPartenzaDifesa() {
      return con(prudente, true, fattoreScambio, scambioBasso);
    }

    /** SCAMBIO BASSO: a place is left open for less, if the new one holds. */
    Config conScambioBasso() {
      return con(prudente, partenzaDifesa, fattoreScambio, true);
    }

    /** The numbers for a target that the enemy takes back {@code ripresa}% of the time. */
    Config perRipresa(final double ripresa) {
      return scambioBasso && ripresa <= sogliaTenuta
          ? con(prudente, partenzaDifesa, fattoreScambioBasso, true)
          : this;
    }

    private Config con(
        final boolean prudent, final boolean guarded, final double trade, final boolean low) {
      return new Config(
          nazioni,
          sogliaVittoria,
          sogliaTenuta,
          costoMinimo,
          forzaMinima,
          guardia,
          passiObiettivo,
          valoreMinimo,
          massimo,
          ripresaCerta,
          costoCerto,
          prudent,
          guarded,
          trade,
          fattoreScambioBasso,
          low);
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

  /** The numbers of the turn: with {@code avanzata_prudente} (off, in no box) the stricter rule. */
  static Config config(final GameState data, final GamePlayer player) {
    Config c = Config.get();
    if (TrasportiUsa.acceso(data, player, StrategaInterruttori.AVANZATA_PRUDENTE)) {
      c = c.prudenti();
    }
    if (TrasportiUsa.acceso(data, player, StrategaInterruttori.SCAMBIO_BASSO)) {
      c = c.conScambioBasso();
    }
    return TrasportiUsa.acceso(data, player, StrategaInterruttori.PARTENZA_DIFESA)
        ? c.conPartenzaDifesa()
        : c;
  }

  // ======================================================================== pure rules

  /** The force goes: it wins, and then holds or is dear to take back (pure). */
  static boolean avanza(
      final double vittoria, final double ripresa, final double costo, final Config c) {
    return vittoria >= c.sogliaVittoria() && regge(ripresa, costo, c);
  }

  static boolean regge(final double ripresa, final double costo, final Config c) {
    return ripresa <= c.sogliaTenuta()
        || (costo >= c.costoMinimo() && !troppoCerta(ripresa, costo, c));
  }

  /**
   * AVANZATA PRUDENTE (29/12): the enemy takes the place back almost surely and not at a high price
   * (pure). 400 games: 34% of these US advances were retaken at once, 5% of those that hold.
   */
  static boolean troppoCerta(final double ripresa, final double costo, final Config c) {
    return c.prudente() && ripresa >= c.ripresaCerta() && costo < c.costoCerto();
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
  record Risposta(double ripresa, double costo, int unita, @Nullable Risposta solaPiuForte) {
    Risposta(final double ripresa, final double costo, final int unita) {
      this(ripresa, costo, unita, null);
    }
  }

  static Risposta risposta(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final Collection<Unit> def) {
    return risposta(proData, calc, t, def, inPortata(proData, calc, t, Set.of()));
  }

  /**
   * Every unit of the strongest enemy that reaches {@code t}. {@code ondate}: with {@code
   * stima_due_nemici} what each enemy brings, in turn order; else empty.
   */
  record Portata(List<Unit> attaccanti, List<Unit> bombardamento, List<Portata> ondate) {
    Portata(final List<Unit> attaccanti, final List<Unit> bombardamento) {
      this(attaccanti, bombardamento, List.of());
    }

    /** The strongest enemy alone. */
    Portata unNemico() {
      return new Portata(attaccanti, bombardamento);
    }
  }

  /** What reaches {@code t} in the enemy's turns, without {@code beaten}. */
  static Portata inPortata(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final Set<Unit> beaten) {
    final GamePlayer player = proData.getPlayer();
    final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
    tm.populateEnemyAttackOptionsOfEveryEnemy(List.of(t), List.of(t));
    final Portata strongest = portata(player, t, beaten, tm.getEnemyAttackOptions().getMax(t));
    if (!dueNemici(proData.getData(), player)) {
      return strongest;
    }
    final Map<GamePlayer, Portata> each = new LinkedHashMap<>();
    for (final ProTerritory p : tm.getEnemyAttackOptions().getAll(t)) {
      final Portata w = portata(player, t, beaten, p);
      if (!w.attaccanti().isEmpty()) {
        each.put(w.attaccanti().get(0).getOwner(), w);
      }
    }
    final List<Portata> waves =
        ProUtils.getEnemyPlayersInTurnOrder(player).stream()
            .filter(each::containsKey)
            .map(each::get)
            .toList();
    return waves.size() < 2
        ? strongest
        : new Portata(strongest.attaccanti(), strongest.bombardamento(), waves);
  }

  static boolean dueNemici(final GameState data, final GamePlayer player) {
    return Config.get().nazioni().contains(player.getName())
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.STIMA_DUE_NEMICI);
  }

  private static Portata portata(
      final GamePlayer player,
      final Territory t,
      final Set<Unit> beaten,
      final @Nullable ProTerritory max) {
    final Set<Unit> att = new LinkedHashSet<>();
    final List<Unit> bombard = new ArrayList<>();
    if (max != null) {
      att.addAll(max.getMaxUnits());
      att.addAll(max.getMaxAmphibUnits());
      // what defends the target now is beaten before
      att.removeIf(
          u -> !player.isAtWar(u.getOwner()) || t.getUnits().contains(u) || beaten.contains(u));
      max.getMaxBombardUnits().stream()
          .filter(u -> player.isAtWar(u.getOwner()))
          .forEach(bombard::add);
    }
    final List<Unit> attackers = new ArrayList<>(att);
    attackers.sort(Comparator.comparing(u -> u.getId().toString()));
    return new Portata(attackers, bombard);
  }

  static Risposta risposta(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final Collection<Unit> def,
      final Portata reach) {
    final List<Unit> att = reach.attaccanti();
    if (att.isEmpty()) {
      return new Risposta(0, 100, 0);
    }
    if (def.isEmpty()) {
      return new Risposta(100, 0, att.size());
    }
    final ProBattleResult r =
        calc.calculateBattleResults(proData, t, att, new ArrayList<>(def), reach.bombardamento());
    final double value = PonteRegnoUnito.tuv(proData, List.copyOf(def));
    if (!reach.ondate().isEmpty()) {
      return inSuccessione(
          reach.ondate(),
          def,
          value,
          new Risposta(r.getWinPercentage(), TieniTesta.costo(value, r.getTuvSwing()), att.size()),
          (w, left) ->
              calc.calculateBattleResults(
                  proData, t, w.attaccanti(), new ArrayList<>(left), w.bombardamento()));
    }
    return new Risposta(r.getWinPercentage(), TieniTesta.costo(value, r.getTuvSwing()), att.size());
  }

  /**
   * STIMA DUE NEMICI: each enemy attacks what the one before has left (pure). The place is lost if
   * any of them wins; what a later one loses counts only as often as it has to attack.
   */
  static Risposta inSuccessione(
      final List<Portata> waves,
      final Collection<Unit> def,
      final double value,
      final Risposta strongest,
      final BiFunction<Portata, Collection<Unit>, ProBattleResult> battle) {
    double holds = 1;
    double swing = 0;
    int units = 0;
    Collection<Unit> left = def;
    for (final Portata w : waves) {
      units += w.attaccanti().size();
      if (holds <= 0) {
        continue;
      }
      if (left.isEmpty()) {
        holds = 0;
        continue;
      }
      final ProBattleResult r = battle.apply(w, left);
      swing += holds * r.getTuvSwing();
      holds *= 1 - r.getWinPercentage() / 100;
      left = r.getAverageDefendersRemaining();
    }
    // never bolder than with the strongest enemy alone: the losses of a nation that may not attack
    // don't make the retake dear
    return new Risposta(
        Math.max(100 * (1 - holds), strongest.ripresa()),
        Math.min(TieniTesta.costo(value, swing), strongest.costo()),
        units,
        strongest);
  }

  static List<Unit> terra(final Collection<Unit> units) {
    return units.stream()
        .filter(Matches.unitIsLand().and(Matches.unitIsNotInfrastructure()))
        .toList();
  }

  /** The troops of the ally that moves right after, before the enemy, and can join {@code t}. */
  private static Set<Unit> seguaci(final ProData proData, final Territory t, final Config c) {
    final GameData data = proData.getData();
    final String next = ReteSbarchi.Config.get().rinforzo().get(proData.getPlayer().getName());
    final GamePlayer ally = next == null ? null : data.getPlayerList().getPlayerId(next);
    if (!attiva(data, ally)) {
      return Set.of();
    }
    final Map<Unit, Route> f = forza(proData, ally, t, Set.of(), c);
    if (c.prudente()) {
      // only those that will follow ({@link #seguito}): the place is a front once taken, and they
      // start from one that is worth less
      final double taken = valoreDopo(proData, t, t, c);
      if (taken < c.valoreMinimo()) {
        return Set.of();
      }
      f.values().removeIf(r -> valoreDopo(proData, r.getStart(), t, c) >= taken);
    }
    return f.keySet();
  }

  /** {@link #valore} of {@code t} when {@code preso} is no longer the enemy's. */
  private static double valoreDopo(
      final ProData proData, final Territory t, final Territory preso, final Config c) {
    final double now = valore(proData, t, c);
    final double lost = SbarcoConcentrato.valore(proData, proData.getPlayer(), preso);
    if (t.equals(preso)) {
      return now - lost;
    }
    final Integer steps =
        RinforzoATerra.vicini(proData.getData(), t, c.passiObiettivo()).get(preso);
    return steps == null ? now : now - RinforzoATerra.peso(lost, steps);
  }

  // ======================================================================== the booking

  /** AVANZATA PRUDENTE: the ally's troops the advance of the round needs, by alliance. */
  static final String KEY_PRENOTATE = "Pro+ avanzata prenotate: ";

  /** The units (ids) promised to the advance on {@code territorio} in {@code round}. */
  record Prenotazione(int round, String territorio, Set<String> unita) {}

  static void prenota(
      final GameData data,
      final GamePlayer player,
      final Territory t,
      final Collection<Unit> units) {
    final JsonObject o = new JsonObject();
    o.addProperty("round", data.getSequence().getRound());
    o.addProperty("territorio", t.getName());
    final JsonArray ids = new JsonArray();
    units.forEach(u -> ids.add(u.getId().toString()));
    o.add("unita", ids);
    ProPlusSettings.allianceOf(data, player)
        .ifPresent(
            a -> {
              data.getProperties().set(KEY_PRENOTATE + a, (Serializable) null);
              data.getProperties().set(KEY_PRENOTATE + a, o.toString());
            });
  }

  /** The booking of the round; null with the switch off or without one. */
  static @Nullable Prenotazione prenotazione(final GameState data, final GamePlayer player) {
    if (!attiva(data, player) || !config(data, player).prudente()) {
      return null;
    }
    final String text =
        ProPlusSettings.allianceOf(data, player)
            .map(a -> data.getProperties().get(KEY_PRENOTATE + a, ""))
            .orElse("");
    if (text.isEmpty()) {
      return null;
    }
    final JsonObject o = JsonParser.parseString(text).getAsJsonObject();
    if (o.get("round").getAsInt() != data.getSequence().getRound()) {
      return null;
    }
    final Set<String> ids = new LinkedHashSet<>();
    o.getAsJsonArray("unita").forEach(e -> ids.add(e.getAsString()));
    return new Prenotazione(o.get("round").getAsInt(), o.get("territorio").getAsString(), ids);
  }

  /**
   * The ids promised to the advance on another place than {@code t}: the landing of the same round
   * does not count them (29/12: the same British were promised to both). Empty with the switch off.
   */
  static Set<String> prenotateAltrove(
      final GameState data, final GamePlayer player, final Territory t) {
    final Prenotazione p = prenotazione(data, player);
    return p == null || p.territorio().equals(t.getName()) ? Set.of() : p.unita();
  }

  /** As {@link #prenotateAltrove}, in the ally's turn: only if the place was really taken. */
  static Set<Unit> prenotateDaTenere(
      final GameState data, final GamePlayer player, final Territory t) {
    final Prenotazione p = prenotazione(data, player);
    if (p == null || p.territorio().equals(t.getName()) || !presa(data, player, p)) {
      return Set.of();
    }
    final Set<Unit> out = new HashSet<>();
    for (final Territory x : data.getMap().getTerritories()) {
      x.getUnits().stream().filter(u -> p.unita().contains(u.getId().toString())).forEach(out::add);
    }
    return out;
  }

  private static boolean presa(
      final GameState data, final GamePlayer player, final Prenotazione p) {
    final Territory t = data.getMap().getTerritoryOrNull(p.territorio());
    return t != null && Matches.isTerritoryAllied(player).test(t);
  }

  /** The fewest of {@code joining} (in order) with which the place holds as with all of them. */
  static List<Unit> servono(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final List<Unit> left,
      final Set<Unit> joining,
      final Risposta all,
      final Config c) {
    final List<Unit> order = List.copyOf(joining);
    final boolean holds = all.ripresa() <= c.sogliaTenuta();
    final int n =
        TieniTesta.minimo(
            order.size(),
            k -> {
              final List<Unit> def = new ArrayList<>(left);
              def.addAll(order.subList(0, k));
              final Risposta r = risposta(proData, calc, t, def);
              return holds ? r.ripresa() : regge(r.ripresa(), r.costo(), c) ? 0 : 100;
            },
            c.sogliaTenuta());
    // -1: the estimate at the edge of the threshold came out differently, all of them
    return n < 0 ? order : order.subList(0, n);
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
    st.rete.guardie.clear();
    try {
      final Config c = config(data, player);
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
        if (r.solaPiuForte() != null) {
          o.addProperty("ripresa_un_nemico", AlleatiR5.round1(r.solaPiuForte().ripresa()));
          o.addProperty("costo_un_nemico_pct", AlleatiR5.round1(r.solaPiuForte().costo()));
        }
        o.addProperty("costo_nemico_pct", AlleatiR5.round1(r.costo()));
        if (!avanza(win, r.ripresa(), r.costo(), c)) {
          o.addProperty(
              "esito",
              r.costo() >= c.costoMinimo() && troppoCerta(r.ripresa(), r.costo(), c)
                  ? "ripresa_certa"
                  : "non_regge");
          continue;
        }
        o.addProperty("esito", "avanza");
        if (c.prudente() && !joining.isEmpty()) {
          final List<Unit> need = servono(proData, calc, t, left, joining, r, c);
          o.addProperty("alleati_prenotati", need.size());
          if (!need.isEmpty()) {
            prenota(data, player, t, need);
          }
        }
        if (c.partenzaDifesa()) {
          // PARTENZA DIFESA: the places left keep the guard they need (switch off: nothing)
          final PartenzaDifesa.Esito e =
              PartenzaDifesa.attacco(
                  proData,
                  calc,
                  t,
                  all,
                  servono(proData, calc, t, left, joining, r, c),
                  c.perRipresa(r.ripresa()));
          o.add("partenze", e.righe());
          o.addProperty("guardie", all.size() - e.vanno().size());
          if (!e.parte()) {
            o.addProperty("esito", "scopre");
            continue;
          }
          all.keySet().retainAll(e.vanno());
          kept.addAll(e.guardie());
          e.guardie().forEach(u -> st.rete.guardie.add(u.getId().toString()));
        }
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
    final Config c = config(data, player);
    final Set<Unit> held = new LinkedHashSet<>();
    for (final Territory t : data.getMap().getTerritories()) {
      t.getUnits().stream()
          .filter(
              u ->
                  !t.isWater()
                      && (st.rete.avanzata.contains(u.getId().toString())
                          || st.rete.guardie.contains(u.getId().toString())))
          .forEach(held::add);
    }
    final Map<Territory, Double> values = valori(proData, c);
    final Set<String> busy = new LinkedHashSet<>(st.comuni);
    busy.addAll(st.rete.avanzata);
    busy.addAll(st.rete.guardie);
    for (final Territory t : conPrenotato(proData, fronti(values, c, c.nazioni()))) {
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
        for (final Unit u : q.guardie()) {
          held.add(u);
          busy.add(u.getId().toString());
          st.rete.guardie.add(u.getId().toString());
        }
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
      if (q.partenze() != null) {
        row.add("partenze", q.partenze());
      }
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

  /** The place the ally advanced to counting on these troops comes first (switch off: the same). */
  private static List<Territory> conPrenotato(final ProData proData, final List<Territory> fronts) {
    final GameData data = proData.getData();
    final Prenotazione p = prenotazione(data, proData.getPlayer());
    if (p == null || !presa(data, proData.getPlayer(), p)) {
      return fronts;
    }
    final Set<Territory> out = new LinkedHashSet<>();
    out.add(data.getMap().getTerritoryOrNull(p.territorio()));
    out.addAll(fronts);
    return List.copyOf(out);
  }

  /** The own troops that can join {@code t} and what the enemy's answer becomes. */
  private record Seguito(
      Map<Unit, Route> forza,
      Risposta sola,
      Risposta insieme,
      boolean regge,
      Set<Unit> guardie,
      @Nullable JsonArray partenze) {}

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
    final Prenotazione p = prenotazione(proData.getData(), proData.getPlayer());
    final Set<String> booked =
        p != null && p.territorio().equals(t.getName()) ? p.unita() : Set.of();
    f.entrySet()
        .removeIf(
            e ->
                !booked.contains(e.getKey().getId().toString())
                    && values.getOrDefault(e.getValue().getStart(), 0.0)
                        >= values.getOrDefault(t, 0.0));
    if (f.isEmpty()) {
      return null;
    }
    final List<Unit> def =
        new ArrayList<>(terra(t.getMatches(Matches.enemyUnit(proData.getPlayer()).negate())));
    final Risposta alone = risposta(proData, calc, t, def);
    if (alone.ripresa() <= c.sogliaTenuta()) {
      return null;
    }
    final List<Unit> there = List.copyOf(def);
    def.addAll(f.keySet());
    final Risposta with = risposta(proData, calc, t, def);
    final boolean holds = regge(with.ripresa(), with.costo(), c);
    if (!holds || !c.partenzaDifesa()) {
      return new Seguito(f, alone, with, holds, Set.of(), null);
    }
    // PARTENZA DIFESA: the guard stays, unless the force ahead needs it (switch off: nothing)
    final PartenzaDifesa.Esito e = PartenzaDifesa.segue(proData, calc, t, there, f, with, c);
    f.keySet().retainAll(e.vanno());
    final List<Unit> joined = new ArrayList<>(there);
    joined.addAll(f.keySet());
    return f.isEmpty()
        ? null
        : new Seguito(f, alone, risposta(proData, calc, t, joined), true, e.guardie(), e.righe());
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
    for (final Territory t : conPrenotato(proData, fronti(values, c, before))) {
      final Seguito q = seguito(proData, calc, t, values, busy, c);
      if (q == null || !q.regge()) {
        continue;
      }
      out.addAll(q.forza().keySet());
      q.forza().keySet().forEach(u -> busy.add(u.getId().toString()));
      // PARTENZA DIFESA: the guards wait too (switch off: none)
      for (final Unit u : q.guardie()) {
        out.add(u);
        busy.add(u.getId().toString());
        st.rete.guardie.add(u.getId().toString());
      }
      final JsonObject row = new JsonObject();
      row.addProperty("territorio", t.getName());
      row.addProperty("unita_tenute", q.forza().size());
      if (q.partenze() != null) {
        row.add("partenze", q.partenze());
      }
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
