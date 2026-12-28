package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.ProPurchaseOrders;
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProMatches;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;

/**
 * Step ALLEATI FORTI, rule {@link StrategaInterruttori#BOMBARDAMENTO_GERMANIA} (the data's nations:
 * USA and United Kingdom). Purchase: from {@code acquisto_dal_round}, while the nation has fewer
 * than {@code bombardieri_minimi} bombers, up to {@code max_acquisto_turno} bombers a turn are
 * MANDATORY in the purchase orders (placed in the data's factory), on top of whatever Hard or the
 * other levers order. From {@code basi_dal_round} the bombers out of range fly in the non-combat
 * move to the safe allied land nearest the targets from which they reach one and come back. From
 * {@code incursioni_dal_round}, at war with the targets' owner: every own bomber is kept out of
 * Hard's attacks and every bomber that reaches a target factory (Western Germany, Germany) and can
 * land bombs it; the bombers are spread over the targets by the damage the factory can still take
 * ({@code danno_medio} per bomber, a target with less than {@code capacita_minima} left is
 * skipped); escorts (free fighters) up to the interceptors; a target with more interceptors than
 * bombers + escorts is skipped. Off: nothing.
 */
public final class BombardamentoGermania {
  private BombardamentoGermania() {}

  /** The raid planned in the combat move (simulation or real), by "nation|round". */
  private static final Map<String, JsonObject> RAID = new ConcurrentHashMap<>();

  public static boolean attivo(@Nullable final GameState data, @Nullable final GamePlayer player) {
    return player != null
        && LeveAlleatiForti.Config.get().bombNazioni().containsKey(player.getName())
        && LeveAlleatiForti.accesa(data, player, StrategaInterruttori.BOMBARDAMENTO_GERMANIA);
  }

  private static int round(final GameState data) {
    return data.getSequence().getRound();
  }

  /** At war with the owner of at least one target. */
  static boolean inGuerra(final GameState data, final GamePlayer player) {
    for (final String n : LeveAlleatiForti.Config.get().bersagli()) {
      final Territory t = data.getMap().getTerritoryOrNull(n);
      if (t != null && t.getOwner() != null && player.isAtWar(t.getOwner())) {
        return true;
      }
    }
    return false;
  }

  /** The raids are on this round (pure rule). */
  static boolean incursioni(final int round, final int from, final boolean atWar) {
    return atWar && round >= from;
  }

  /** Bombers to order this turn (pure rule). */
  static int daComprare(
      final int round, final int from, final int own, final int min, final int max) {
    if (round < from || own >= min) {
      return 0;
    }
    return Math.min(max, min - own);
  }

  // ============================================================================== purchase

  /**
   * The purchase orders with the mandatory bombers added (or orders with only those). {@code base}
   * unchanged when the rule asks for none.
   */
  public static Optional<ProPurchaseOrders> ordini(
      final ProData proData, final Optional<ProPurchaseOrders> base) {
    final GameState data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    if (!attivo(data, player)) {
      return base;
    }
    try {
      final LeveAlleatiForti.Config c = LeveAlleatiForti.Config.get();
      final LeveAlleatiForti.Bombardiere b = c.bombNazioni().get(player.getName());
      final int n =
          BombardieriPresto.attiva(data, player)
              ? BombardieriPresto.mancanti(data, player)
              : daComprare(
                  round(data),
                  c.acquistoDalRound(),
                  proprie(data, player, c.bombTipo()).size(),
                  b.minimi(),
                  c.maxAcquistoTurno());
      if (n <= 0) {
        return base;
      }
      final ProPurchaseOrders.Mandatory m =
          new ProPurchaseOrders.Mandatory(c.bombTipo(), List.of(c.bombTipo()), n, b.fabbrica());
      if (base.isEmpty()) {
        return Optional.of(
            new ProPurchaseOrders(
                "bombardamento_germania", List.of(), List.of(m), List.of(), List.of(), 0));
      }
      final ProPurchaseOrders o = base.get();
      final List<ProPurchaseOrders.Mandatory> all = new ArrayList<>();
      all.add(m);
      all.addAll(o.mandatory());
      return Optional.of(
          new ProPurchaseOrders(
              o.label() + " + bombardamento_germania",
              o.mix(),
              List.copyOf(all),
              o.preferredPlacement(),
              o.stagingTerritories(),
              o.minimumShare()));
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] ALLEATI FORTI, acquisto dei bombardieri: " + e);
      return base;
    }
  }

  /** After the real purchase: the row with the bombers owned and bought. Never throws. */
  public static void registraAcquisto(final GameState data, final GamePlayer player) {
    if (!attivo(data, player)) {
      return;
    }
    try {
      final LeveAlleatiForti.Config c = LeveAlleatiForti.Config.get();
      final int bought =
          (int)
              player.getUnitCollection().stream()
                  .filter(u -> u.getType().getName().equals(c.bombTipo()))
                  .count();
      final JsonObject row = new JsonObject();
      row.addProperty("bombardieri_posseduti", proprie(data, player, c.bombTipo()).size());
      row.addProperty("bombardieri_comprati", bought);
      row.addProperty("minimi", c.bombNazioni().get(player.getName()).minimi());
      LeveAlleatiForti.registra(
          data,
          player,
          LeveAlleatiForti.TIPO_BOMBARDAMENTO,
          "FORTI_BOMB_ACQUISTO",
          "bombardieri comprati nel turno",
          row);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] ALLEATI FORTI, registro acquisto: " + e);
    }
  }

  // ============================================================================== held units

  /** From the raids' round, at war: every own bomber stays out of Hard's attacks. */
  public static Set<Unit> trattenute(final ProData proData) {
    final GameState data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    if (!attivo(data, player)) {
      return Set.of();
    }
    final LeveAlleatiForti.Config c = LeveAlleatiForti.Config.get();
    // BOMBARDIERI PRESTO: from the first round, they are not to be lost before the raids
    if (!BombardieriPresto.attiva(data, player)
        && !incursioni(round(data), c.incursioniDalRound(), inGuerra(data, player))) {
      return Set.of();
    }
    return new LinkedHashSet<>(proprie(data, player, c.bombTipo()));
  }

  // ================================================================================== raid

  /** A target factory and the damage it can still take. */
  record Bersaglio(Territory territorio, Unit fabbrica, int capacita) {}

  /** The targets: enemy-owned at war, a factory that can still take damage. */
  static List<Bersaglio> bersagli(final GameState data, final GamePlayer player) {
    final List<Bersaglio> out = new ArrayList<>();
    for (final String n : LeveAlleatiForti.Config.get().bersagli()) {
      final Territory t = data.getMap().getTerritoryOrNull(n);
      if (t == null || t.getOwner() == null || !player.isAtWar(t.getOwner())) {
        continue;
      }
      final Unit f = BombardamentoMosca.danneggiabile(t, t.getOwner());
      if (f != null) {
        out.add(new Bersaglio(t, f, f.getHowMuchMoreDamageCanThisUnitTake(t)));
      }
    }
    return out;
  }

  /**
   * Spreads the bombers over the targets (pure rule): each bomber, in order, goes to the target it
   * reaches with the most damage left after the bombers already assigned ({@code damage} each);
   * none if that is under {@code minimum}. Returns bomber index → target index (-1 = none).
   */
  static int[] ripartisci(
      final List<Set<Integer>> reach,
      final int[] capacity,
      final double damage,
      final int minimum) {
    final int[] out = new int[reach.size()];
    final int[] assigned = new int[capacity.length];
    for (int i = 0; i < reach.size(); i++) {
      int best = -1;
      double bestLeft = 0;
      for (final int t : reach.get(i)) {
        final double left = capacity[t] - assigned[t] * damage;
        if (best < 0 || left > bestLeft) {
          best = t;
          bestLeft = left;
        }
      }
      if (best >= 0 && bestLeft < minimum) {
        best = -1;
      }
      out[i] = best;
      if (best >= 0) {
        assigned[best]++;
      }
    }
    return out;
  }

  /**
   * Combat move (after Hard chose its attacks; simulation copy or real board): the raids with every
   * bomber not used by Hard that reaches a target and can land, escorts if needed.
   */
  public static void bombarda(final ProData proData, final Map<Territory, ProTerritory> attackMap) {
    final GamePlayer player = proData.getPlayer();
    final GameState data = proData.getData();
    if (player == null || !attivo(data, player)) {
      return;
    }
    try {
      final LeveAlleatiForti.Config c = LeveAlleatiForti.Config.get();
      final int round = round(data);
      if (!incursioni(
          round, BombardieriPresto.incursioniDalRound(data, player), inGuerra(data, player))) {
        return;
      }
      final JsonObject raid = new JsonObject();
      raid.addProperty("round", round);
      final List<Bersaglio> targets = bersagli(data, player);
      final Set<Unit> committed = new HashSet<>();
      for (final ProTerritory p : attackMap.values()) {
        committed.addAll(p.getUnits());
        committed.addAll(p.getBombers());
        committed.addAll(p.getAmphibAttackMap().keySet());
        p.getAmphibAttackMap().values().forEach(committed::addAll);
        committed.addAll(p.getBombardTerritoryMap().keySet());
      }
      // which bomber reaches which target
      final Map<Unit, Set<Integer>> reachOf = new LinkedHashMap<>();
      for (int i = 0; i < targets.size(); i++) {
        for (final Unit u :
            BombardamentoMosca.raggiungibili(
                proData, player, targets.get(i).territorio(), c.bombTipo(), committed)) {
          reachOf.computeIfAbsent(u, x -> new LinkedHashSet<>()).add(i);
        }
      }
      final List<Unit> bombers = new ArrayList<>(reachOf.keySet());
      bombers.sort(
          Comparator.comparingInt((Unit u) -> reachOf.get(u).size())
              .thenComparing(u -> u.getId().toString()));
      final int[] capacity = targets.stream().mapToInt(Bersaglio::capacita).toArray();
      final List<Set<Integer>> reach =
          bombers.stream().map(reachOf::get).map(s -> (Set<Integer>) s).toList();
      // SCORTA BOMBARDIERI: first the targets the fighters can cover (switch off: no change)
      final int[] choice =
          ScortaBombardieri.attiva(data, player)
              ? ScortaBombardieri.ripartisci(
                  reach,
                  ScortaBombardieri.ordine(proData, targets, reach, committed),
                  capacity,
                  c.dannoMedio(),
                  c.capacitaMinima())
              : ripartisci(reach, capacity, c.dannoMedio(), c.capacitaMinima());
      final JsonArray rows = new JsonArray();
      final Set<Unit> escortsUsed = new HashSet<>(committed);
      for (int t = 0; t < targets.size(); t++) {
        final Bersaglio b = targets.get(t);
        final List<Unit> mine = new ArrayList<>();
        for (int i = 0; i < bombers.size(); i++) {
          if (choice[i] == t) {
            mine.add(bombers.get(i));
          }
        }
        final JsonObject row = new JsonObject();
        row.addProperty("bersaglio", b.territorio().getName());
        row.addProperty("capacita", b.capacita());
        row.addProperty("danno_prima", b.fabbrica().getUnitDamage());
        row.addProperty("fabbrica", b.fabbrica().getId().toString());
        final int interceptors =
            b.territorio()
                .getMatches(Matches.enemyUnit(player).and(Matches.unitCanIntercept()))
                .size();
        row.addProperty("intercettori", interceptors);
        final List<Unit> escorts = new ArrayList<>();
        if (!mine.isEmpty() && interceptors > 0) {
          for (final Unit u :
              BombardamentoMosca.raggiungibili(
                  proData, player, b.territorio(), c.scortaTipo(), escortsUsed)) {
            if (escorts.size() < interceptors && u.getUnitAttachment().canEscort()) {
              escorts.add(u);
            }
          }
        }
        if (!mine.isEmpty() && interceptors > mine.size() + escorts.size()) {
          row.addProperty("nota", "troppi intercettori: incursione saltata");
          mine.clear();
          escorts.clear();
        }
        escortsUsed.addAll(escorts);
        final JsonArray ids = new JsonArray();
        mine.forEach(u -> ids.add(u.getId().toString()));
        row.add("bombardieri", ids);
        final JsonArray eids = new JsonArray();
        escorts.forEach(u -> eids.add(u.getId().toString()));
        row.add("scorta", eids);
        if (!mine.isEmpty()) {
          final ProTerritory pt =
              attackMap.computeIfAbsent(b.territorio(), x -> new ProTerritory(x, proData));
          pt.getBombers().addAll(mine);
          pt.getBombers().addAll(escorts);
        }
        rows.add(row);
      }
      raid.add("bersagli", rows);
      raid.addProperty("bombardieri_posseduti", proprie(data, player, c.bombTipo()).size());
      raid.addProperty("bombardieri_in_portata", bombers.size());
      RAID.put(player.getName() + "|" + round, raid);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] ALLEATI FORTI, bombardamento: " + e);
    }
  }

  /**
   * Non-combat move (real board, before Hard's): the rows of the raids planned this turn with their
   * outcome (damage done, planes lost). Never throws.
   */
  public static void esito(final GameState data, final GamePlayer player) {
    if (!attivo(data, player)) {
      return;
    }
    try {
      final LeveAlleatiForti.Config c = LeveAlleatiForti.Config.get();
      final int round = round(data);
      if (!incursioni(
          round, BombardieriPresto.incursioniDalRound(data, player), inGuerra(data, player))) {
        return;
      }
      final JsonObject raid = RAID.remove(player.getName() + "|" + round);
      final Set<String> alive = new HashSet<>();
      for (final Territory t : data.getMap().getTerritories()) {
        t.getUnits().forEach(u -> alive.add(u.getId().toString()));
      }
      int raids = 0;
      if (raid != null) {
        for (final var e : raid.getAsJsonArray("bersagli")) {
          final JsonObject r = e.getAsJsonObject();
          final JsonObject row = new JsonObject();
          row.addProperty("bersaglio", r.get("bersaglio").getAsString());
          row.addProperty("intercettori", r.get("intercettori").getAsInt());
          final int used = r.getAsJsonArray("bombardieri").size();
          row.addProperty("bombardieri_usati", used);
          row.addProperty("scorta", r.getAsJsonArray("scorta").size());
          if (r.has("nota")) {
            row.addProperty("nota", r.get("nota").getAsString());
          }
          if (used == 0) {
            LeveAlleatiForti.registra(
                data,
                player,
                LeveAlleatiForti.TIPO_BOMBARDAMENTO,
                "FORTI_BOMB_NO",
                r.has("nota") ? r.get("nota").getAsString() : "nessun bombardiere assegnato",
                row);
            continue;
          }
          raids++;
          int lost = 0;
          for (final var x : r.getAsJsonArray("bombardieri")) {
            if (!alive.contains(x.getAsString())) {
              lost++;
            }
          }
          int escortsLost = 0;
          for (final var x : r.getAsJsonArray("scorta")) {
            if (!alive.contains(x.getAsString())) {
              escortsLost++;
            }
          }
          final Territory t = data.getMap().getTerritoryOrNull(r.get("bersaglio").getAsString());
          final int before = r.get("danno_prima").getAsInt();
          int after = before;
          if (t != null) {
            for (final Unit u : t.getUnits()) {
              if (u.getId().toString().equals(r.get("fabbrica").getAsString())) {
                after = u.getUnitDamage();
              }
            }
          }
          row.addProperty("danno_prima", before);
          row.addProperty("danno_dopo", after);
          row.addProperty("danno_inflitto", Math.max(0, after - before));
          row.addProperty("bombardieri_persi", lost);
          row.addProperty("scorta_persa", escortsLost);
          LeveAlleatiForti.registra(
              data,
              player,
              LeveAlleatiForti.TIPO_BOMBARDAMENTO,
              "FORTI_BOMB_ESITO",
              "incursione sulla fabbrica",
              row);
        }
      }
      final JsonObject row = new JsonObject();
      row.addProperty("incursioni", raids);
      row.addProperty(
          "bombardieri_posseduti",
          raid == null
              ? proprie(data, player, c.bombTipo()).size()
              : raid.get("bombardieri_posseduti").getAsInt());
      row.addProperty(
          "bombardieri_in_portata",
          raid == null ? 0 : raid.get("bombardieri_in_portata").getAsInt());
      LeveAlleatiForti.registra(
          data,
          player,
          LeveAlleatiForti.TIPO_BOMBARDAMENTO,
          "FORTI_BOMB_TURNO",
          raid == null ? "nessun piano d'attacco con la regola" : "incursioni del turno",
          row);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] ALLEATI FORTI, esito del bombardamento: " + e);
    }
  }

  /**
   * Non-combat move (real board, before Hard's), from {@code basi_dal_round}: the bombers on allied
   * land that cannot reach a target and come back fly to the safe allied land (best enemy attack
   * under {@code soglia_base_pct}) nearest the targets from which they can; if the base is too far
   * for this turn, to the allied land within reach nearest to it. Returns the bombers moved or
   * already in range (Hard leaves them). Never throws.
   */
  public static Set<Unit> basi(
      final ProData proData, final ProOddsCalculator calc, final IMoveDelegate del) {
    final Set<Unit> held = new LinkedHashSet<>();
    final GameState data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    if (!attivo(data, player)) {
      return held;
    }
    try {
      final LeveAlleatiForti.Config c = LeveAlleatiForti.Config.get();
      final boolean early = BombardieriPresto.attiva(data, player);
      if (early && !inGuerra(data, player)) {
        return raccogli(data, player, del);
      }
      if (round(data) < BombardieriPresto.basiDalRound(data, player)) {
        return held;
      }
      final List<Territory> targets = new ArrayList<>();
      for (final String n : c.bersagli()) {
        final Territory t = data.getMap().getTerritoryOrNull(n);
        if (t != null && t.getOwner() != null && player.isAtWar(t.getOwner())) {
          targets.add(t);
        }
      }
      final var type = data.getUnitTypeList().getUnitType(c.bombTipo());
      if (targets.isEmpty() || type.isEmpty()) {
        return held;
      }
      final java.util.function.Predicate<Territory> landing =
          Matches.airCanLandOnThisAlliedNonConqueredLandTerritory(player);
      // candidate bases: allied land from which a target is reachable with a way back
      final List<Territory> bases = new ArrayList<>();
      for (final Territory x : data.getMap().getTerritories()) {
        if (!x.isWater()
            && landing.test(x)
            && inPortata(data, x, targets, Portata.movimento(data, player, type.get(), x))) {
          bases.add(x);
        }
      }
      bases.sort(
          Comparator.comparingInt(
                  (Territory x) ->
                      -contaInPortata(
                          data, x, targets, Portata.movimento(data, player, type.get(), x)))
              .thenComparingInt(x -> distanzaMinima(data, x, targets))
              .thenComparing(Territory::getName));
      Territory base = null;
      double baseWin = 0;
      for (final Territory x : bases) {
        final double w = rischio(proData, calc, x);
        if (w < c.sogliaBase()) {
          base = x;
          baseWin = w;
          break;
        }
      }
      int moved = 0;
      int towards = 0;
      int back = 0;
      int inRange = 0;
      final Map<Unit, Territory> where = new LinkedHashMap<>();
      for (final Territory x : data.getMap().getTerritories()) {
        for (final Unit u : x.getUnits()) {
          if (u.isOwnedBy(player) && u.getType().getName().equals(c.bombTipo())) {
            where.put(u, x);
          }
        }
      }
      final JsonArray still = new JsonArray();
      for (final var e : where.entrySet()) {
        final Unit u = e.getKey();
        final Territory at = e.getValue();
        final String place = at.getName() + ", mosse " + u.getMovementLeft();
        if (at.isWater() || !landing.test(at)) {
          // BOMBARDIERI PRESTO: back to the base, ready for the next raid
          if (early
              && (base != null && vola(data, player, u, at, base, del)
                  || atterra(proData, calc, u, at, bases, del))) {
            held.add(u);
            back++;
          } else if (early) {
            still.add(place + ", lo atterra Hard");
          }
          continue; // after a raid: Hard lands it
        }
        if (inPortata(data, at, targets, Portata.movimento(data, player, type.get(), at))) {
          held.add(u);
          inRange++;
          continue;
        }
        if (base == null || u.getMovementLeft().signum() <= 0) {
          still.add(place + (base == null ? ", nessuna base" : ""));
          continue;
        }
        final java.util.function.Predicate<Territory> air =
            ProMatches.territoryCanMoveAirUnits(data, player, false);
        final Optional<Route> r = data.getMap().getRouteForUnit(at, base, air, u, player);
        if (r.isPresent()
            && r.get().numberOfSteps() <= u.getMovementLeft().intValue()
            && del.performMove(new MoveDescription(List.of(u), r.get())).isEmpty()) {
          held.add(u);
          moved++;
          continue;
        }
        // too far for one turn: the allied land within reach nearest the base
        final int now = data.getMap().getDistance(at, base);
        Territory step = null;
        Route stepRoute = null;
        int stepDistance = now;
        for (final Territory x : data.getMap().getTerritories()) {
          if (x.isWater() || x.equals(at) || !landing.test(x)) {
            continue;
          }
          final int d = data.getMap().getDistance(x, base);
          if (d < 0 || d >= stepDistance) {
            continue;
          }
          final Optional<Route> rx = data.getMap().getRouteForUnit(at, x, air, u, player);
          if (rx.isPresent() && rx.get().numberOfSteps() <= u.getMovementLeft().intValue()) {
            step = x;
            stepRoute = rx.get();
            stepDistance = d;
          }
        }
        if (step != null && del.performMove(new MoveDescription(List.of(u), stepRoute)).isEmpty()) {
          held.add(u);
          towards++;
        } else {
          still.add(place + ", passi dalla base " + now);
        }
      }
      final JsonObject row = new JsonObject();
      row.addProperty("base", base == null ? "" : base.getName());
      row.addProperty("vittoria_nemica_base", LeveAlleatiForti.r1(baseWin));
      row.addProperty("bombardieri", where.size());
      row.addProperty("gia_in_portata", inRange);
      row.addProperty("spostati_alla_base", moved);
      row.addProperty("spostati_verso_la_base", towards);
      if (early) {
        row.addProperty("tornati_alla_base", back);
        row.add("fermi", still);
      }
      LeveAlleatiForti.registra(
          data,
          player,
          LeveAlleatiForti.TIPO_BOMBARDAMENTO,
          "FORTI_BOMB_BASE",
          "bombardieri fuori portata verso la base sicura piu' vicina ai bersagli",
          row);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] ALLEATI FORTI, basi dei bombardieri: " + e);
    }
    return held;
  }

  /** The best enemy attack's win next turn on {@code x} as it stands. */
  static double rischio(final ProData proData, final ProOddsCalculator calc, final Territory x) {
    final LeveItalia.Minaccia m = LeveItalia.minaccia(proData, calc, x);
    final List<Unit> def =
        x.getMatches(
            Matches.isUnitAllied(proData.getPlayer()).and(Matches.unitIsNotInfrastructure()));
    return m.vuota() ? 0 : LeveItalia.vittoria(proData, calc, x, m, def);
  }

  /** After a raid, the base too far: the first other safe base the bomber still reaches. */
  private static boolean atterra(
      final ProData proData,
      final ProOddsCalculator calc,
      final Unit u,
      final Territory at,
      final List<Territory> bases,
      final IMoveDelegate del) {
    final GameState data = proData.getData();
    final int left = u.getMovementLeft().intValue();
    for (final Territory x : bases) {
      final int d = data.getMap().getDistance(at, x);
      if (d >= 1
          && d <= left
          && rischio(proData, calc, x) < LeveAlleatiForti.Config.get().sogliaBase()
          && vola(data, proData.getPlayer(), u, at, x, del)) {
        return true;
      }
    }
    return false;
  }

  /** BOMBARDIERI PRESTO, before the war: the bombers wait at the nation's factory of the data. */
  private static Set<Unit> raccogli(
      final GameState data, final GamePlayer player, final IMoveDelegate del) {
    final Set<Unit> held = new LinkedHashSet<>();
    final LeveAlleatiForti.Config c = LeveAlleatiForti.Config.get();
    final Territory home =
        data.getMap().getTerritoryOrNull(c.bombNazioni().get(player.getName()).fabbrica());
    if (home == null || !home.isOwnedBy(player)) {
      return held;
    }
    for (final Territory t : data.getMap().getTerritories()) {
      for (final Unit u : List.copyOf(t.getUnitCollection().getUnits())) {
        if (u.isOwnedBy(player)
            && u.getType().getName().equals(c.bombTipo())
            && (t.equals(home) || vola(data, player, u, t, home, del))) {
          held.add(u);
        }
      }
    }
    return held;
  }

  private static boolean vola(
      final GameState data,
      final GamePlayer player,
      final Unit u,
      final Territory from,
      final Territory to,
      final IMoveDelegate del) {
    final Optional<Route> r =
        data.getMap()
            .getRouteForUnit(
                from, to, ProMatches.territoryCanMoveAirUnits(data, player, false), u, player);
    return r.isPresent()
        && r.get().numberOfSteps() <= u.getMovementLeft().intValue()
        && del.performMove(new MoveDescription(List.of(u), r.get())).isEmpty();
  }

  private static boolean inPortata(
      final GameState data, final Territory x, final List<Territory> targets, final int range) {
    return contaInPortata(data, x, targets, range) > 0;
  }

  private static int contaInPortata(
      final GameState data, final Territory x, final List<Territory> targets, final int range) {
    int n = 0;
    for (final Territory t : targets) {
      final int d = data.getMap().getDistance(x, t);
      if (d >= 1 && 2 * d <= range) {
        n++;
      }
    }
    return n;
  }

  private static int distanzaMinima(
      final GameState data, final Territory x, final List<Territory> targets) {
    int best = Integer.MAX_VALUE;
    for (final Territory t : targets) {
      final int d = data.getMap().getDistance(x, t);
      if (d >= 0) {
        best = Math.min(best, d);
      }
    }
    return best;
  }

  static List<Unit> proprie(final GameState data, final GamePlayer player, final String type) {
    final List<Unit> out = new ArrayList<>();
    for (final Territory t : data.getMap().getTerritories()) {
      t.getUnitCollection().stream()
          .filter(u -> u.isOwnedBy(player) && u.getType().getName().equals(type))
          .forEach(out::add);
    }
    return out;
  }
}
