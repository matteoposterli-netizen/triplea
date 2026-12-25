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
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.UnitUtils;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.ProPurchaseOrders;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProMatches;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.battle.AirBattle;
import games.strategy.triplea.delegate.battle.IBattle;
import games.strategy.triplea.delegate.data.BattleRecord;
import games.strategy.triplea.delegate.data.BattleRecords;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.util.TuvCostsCalculator;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import javax.annotation.Nullable;

/**
 * Step DIFESA AEREA (16/12, from Matteo's real game of 12/12: Germany spent almost all its income
 * repairing the bombed factories and bought no fighter). Two switches per alliance (data {@value
 * #RESOURCE}, default off), for every strategist nation of the alliance that turns them on:
 *
 * <ul>
 *   <li>{@link StrategaInterruttori#RIPARAZIONI_MISURATE}: instead of repairing the whole damage of
 *       every factory (Hard), the smallest repair, over all the nation's factories together, after
 *       which the placement capacity is enough for the units the PUs left can buy ({@link #piano});
 *   <li>{@link StrategaInterruttori#CACCIA_INTERCETTORI}: the fighters in a bombed territory take
 *       off to intercept when the expected TUV taken from the raid is at least the expected TUV
 *       lost (Hard never intercepts); a factory with enemy bombers in range wants fighters (a share
 *       of those bombers): mandatory fighters in the purchase orders, fighters brought there in the
 *       non-combat move and kept out of Hard's attacks.
 * </ul>
 *
 * Off: nothing runs.
 */
public final class DifesaAerea {
  private DifesaAerea() {}

  public static final String RESOURCE = "proplus/strategia/difesa-aerea.json";

  static final String TIPO_RIPARAZIONI = "difesa_riparazioni";
  static final String TIPO_CACCIA = "difesa_caccia";
  static final String TIPO_DECOLLO = "difesa_decollo";

  static final List<StrategaInterruttori> LEVE =
      List.of(StrategaInterruttori.RIPARAZIONI_MISURATE, StrategaInterruttori.CACCIA_INTERCETTORI);

  private static final AtomicLong SEQ = new AtomicLong();

  /** The repair plan of the turn, by "data|nation|round". */
  private static final Map<String, Map<Unit, Integer>> PIANI = new ConcurrentHashMap<>();

  /** The data file. */
  record Config(
      Map<String, Boolean> diDefault,
      int unitaInPiu,
      String cacciaTipo,
      int bombardieriMinimi,
      int roundIncursioni,
      double rapporto,
      int massimoPerFabbrica,
      int maxAcquistoTurno,
      double dannoEvitato,
      double sogliaDecollo) {

    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = DifesaAerea.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          cache =
              parse(
                  JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                      .getAsJsonObject());
        } catch (final IOException e) {
          throw new IllegalStateException("File dello step DIFESA AEREA non valido: " + e, e);
        }
      }
      return cache;
    }

    static Config parse(final JsonObject o) {
      final Map<String, Boolean> def = new LinkedHashMap<>();
      o.getAsJsonObject("acceso_di_default")
          .entrySet()
          .forEach(e -> def.put(e.getKey(), v(e.getValue()).getAsBoolean()));
      final JsonObject r = o.getAsJsonObject("riparazioni");
      final JsonObject c = o.getAsJsonObject("caccia");
      return new Config(
          Map.copyOf(def),
          v(r.get("unita_in_piu")).getAsInt(),
          v(c.get("tipo")).getAsString(),
          v(c.get("bombardieri_minimi")).getAsInt(),
          v(c.get("round_incursioni")).getAsInt(),
          v(c.get("rapporto")).getAsDouble(),
          v(c.get("massimo_per_fabbrica")).getAsInt(),
          v(c.get("max_acquisto_turno")).getAsInt(),
          v(c.get("danno_evitato")).getAsDouble(),
          v(c.get("soglia_decollo")).getAsDouble());
    }

    boolean diDefault(final StrategaInterruttori s) {
      return diDefault.getOrDefault(s.id(), false);
    }

    private static JsonElement v(final JsonElement e) {
      return e.isJsonObject() && e.getAsJsonObject().has("valore")
          ? e.getAsJsonObject().get("valore")
          : e;
    }
  }

  // ================================================================================== switches

  public static boolean riparazioni(
      @Nullable final GameState data, @Nullable final GamePlayer player) {
    return LeveP13.accesa(data, player, StrategaInterruttori.RIPARAZIONI_MISURATE);
  }

  public static boolean caccia(@Nullable final GameState data, @Nullable final GamePlayer player) {
    return LeveP13.accesa(data, player, StrategaInterruttori.CACCIA_INTERCETTORI);
  }

  // =================================================================================== repairs

  /**
   * Pure rule: the repair of each damaged factory ({@code damage[i]}, full production {@code
   * full[i]}) so that the total capacity ({@code other} = the undamaged factories) places every
   * unit the PUs left can buy ({@code (pu - repaired) / cost}) plus {@code extra}. A repaired point
   * costs 1 PU and gives back 1 capacity point once the damage is below the production. The points
   * that give capacity soonest first.
   */
  static int[] piano(
      final int[] damage,
      final int[] full,
      final int other,
      final int pu,
      final int cost,
      final int extra) {
    final int n = damage.length;
    final int[] r = new int[n];
    if (cost <= 0) {
      System.arraycopy(damage, 0, r, 0, n);
      return r;
    }
    int repaired = 0;
    while (true) {
      int capacity = other;
      for (int i = 0; i < n; i++) {
        capacity += Math.max(0, full[i] - (damage[i] - r[i]));
      }
      final int units = Math.max(0, pu - repaired) / cost;
      if (capacity >= units + (units > 0 ? extra : 0) || repaired >= pu) {
        return r;
      }
      // the factory whose next capacity point costs the fewest repaired points
      int best = -1;
      int bestPoints = Integer.MAX_VALUE;
      for (int i = 0; i < n; i++) {
        final int left = damage[i] - r[i];
        if (left <= 0 || full[i] <= 0) {
          continue;
        }
        final int points = Math.max(1, left - full[i] + 1);
        if (points < bestPoints) {
          best = i;
          bestPoints = points;
        }
      }
      if (best < 0) {
        return r;
      }
      r[best]++;
      repaired++;
    }
  }

  /** The repair of {@code factory} (the whole damage with the switch off). Never throws. */
  public static int ripara(
      final ProData proData, final Unit factory, final int damage, final int pusRemaining) {
    final GamePlayer player = proData.getPlayer();
    final GameState data = proData.getData();
    if (player == null || !riparazioni(data, player)) {
      return damage;
    }
    try {
      final String key =
          System.identityHashCode(data)
              + "|"
              + player.getName()
              + "|"
              + data.getSequence().getRound();
      Map<Unit, Integer> plan = PIANI.get(key);
      if (plan == null || !plan.containsKey(factory)) {
        if (PIANI.size() > 64) {
          PIANI.clear();
        }
        plan = calcola(proData, pusRemaining);
        PIANI.put(key, plan);
      }
      return Math.min(damage, plan.getOrDefault(factory, damage));
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] DIFESA AEREA, riparazioni: " + e);
      return damage;
    }
  }

  private static Map<Unit, Integer> calcola(final ProData proData, final int pu) {
    final GameState data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final List<Unit> damaged = new ArrayList<>();
    final List<Territory> where = new ArrayList<>();
    int other = 0;
    for (final Territory t : data.getMap().getTerritories()) {
      if (!ProMatches.territoryHasFactoryAndIsNotConqueredOwnedLand(player).test(t)) {
        continue;
      }
      final Optional<Unit> f =
          UnitUtils.getBiggestProducer(
              t.getMatches(Matches.unitIsOwnedBy(player).and(Matches.unitCanProduceUnits())),
              t,
              player,
              false);
      if (f.isEmpty()) {
        continue;
      }
      if (Matches.unitCanProduceUnitsAndCanBeDamaged().test(f.get())
          && f.get().getUnitDamage() > 0) {
        damaged.add(f.get());
        where.add(t);
      } else {
        other += UnitUtils.getHowMuchCanUnitProduce(f.get(), t, true, true);
      }
    }
    final int[] damage = new int[damaged.size()];
    final int[] full = new int[damaged.size()];
    for (int i = 0; i < damaged.size(); i++) {
      damage[i] = damaged.get(i).getUnitDamage();
      full[i] = UnitUtils.getHowMuchCanUnitProduce(damaged.get(i), where.get(i), false, true);
    }
    final int cost =
        proData.getPurchaseOptions().getLandOptions().stream()
            .filter(o -> o.getQuantity() > 0)
            .mapToInt(o -> (int) Math.ceil((double) o.getCost() / o.getQuantity()))
            .filter(c -> c > 0)
            .min()
            .orElse(0);
    final int[] r = piano(damage, full, other, pu, cost, Config.get().unitaInPiu());
    final Map<Unit, Integer> out = new LinkedHashMap<>();
    final JsonArray rows = new JsonArray();
    int totalDamage = 0;
    int totalRepaired = 0;
    for (int i = 0; i < damaged.size(); i++) {
      out.put(damaged.get(i), r[i]);
      totalDamage += damage[i];
      totalRepaired += r[i];
      final JsonObject o = new JsonObject();
      o.addProperty("territorio", where.get(i).getName());
      o.addProperty("danno", damage[i]);
      o.addProperty("capacita_piena", full[i]);
      o.addProperty("riparato", r[i]);
      rows.add(o);
    }
    if (!damaged.isEmpty()) {
      final JsonObject p = new JsonObject();
      p.addProperty("pu", pu);
      p.addProperty("costo_unita", cost);
      p.addProperty("capacita_altre", other);
      p.addProperty("danno", totalDamage);
      p.addProperty("riparato", totalRepaired);
      p.addProperty("risparmiato", totalDamage - totalRepaired);
      p.add("fabbriche", rows);
      registra(
          data,
          player,
          TIPO_RIPARAZIONI,
          "RIPARAZIONI_MISURATE",
          "riparati "
              + totalRepaired
              + " punti su "
              + totalDamage
              + " (PU "
              + pu
              + ", capacita' delle altre fabbriche "
              + other
              + ")",
          p);
    }
    return out;
  }

  // =================================================================================== fighters

  /** A threatened factory: its territory, enemy bombers in range, fighters wanted and owned. */
  record Minacciata(Territory territorio, int bombardieri, int voluti, int presenti) {}

  /** Pure rule: fighters wanted at a factory with {@code bombers} enemy bombers in range. */
  static int voluti(final int bombers, final Config c) {
    if (bombers < c.bombardieriMinimi()) {
      return 0;
    }
    return Math.min(c.massimoPerFabbrica(), (int) Math.ceil(c.rapporto() * bombers));
  }

  /**
   * The own damageable factories raided by an enemy in the last rounds ({@code round_incursioni})
   * with enemy bombers in range, most bombers first.
   */
  static List<Minacciata> minacciate(final GameState data, final GamePlayer player) {
    final Config c = Config.get();
    final Map<Unit, Territory> bombers = new LinkedHashMap<>();
    for (final Territory t : data.getMap().getTerritories()) {
      for (final Unit u : t.getUnits()) {
        if (Matches.unitIsStrategicBomber().test(u) && player.isAtWar(u.getOwner())) {
          bombers.put(u, t);
        }
      }
    }
    final List<Minacciata> out = new ArrayList<>();
    if (bombers.isEmpty()) {
      return out;
    }
    final Set<Territory> raided = bombardate(data, player, c.roundIncursioni());
    for (final Territory t : data.getMap().getTerritories()) {
      if (t.isWater()
          || !t.isOwnedBy(player)
          || !raided.contains(t)
          || !t.anyUnitsMatch(
              Matches.unitIsOwnedBy(player).and(Matches.unitCanProduceUnitsAndCanBeDamaged()))) {
        continue;
      }
      int n = 0;
      for (final var e : bombers.entrySet()) {
        final int range = Portata.movimento(data, e.getKey(), e.getValue());
        final int d = data.getMap().getDistance(e.getValue(), t);
        if (d >= 0 && d <= range) {
          n++;
        }
      }
      final int wanted = voluti(n, c);
      if (wanted > 0) {
        out.add(new Minacciata(t, n, wanted, propri(t, player, c).size()));
      }
    }
    out.sort(
        Comparator.comparingInt((Minacciata m) -> -m.bombardieri())
            .thenComparing(m -> m.territorio().getName()));
    return out;
  }

  /**
   * The territories where an enemy at war of {@code player} made a bombing raid in this round or in
   * the {@code rounds} before (battle records).
   */
  static Set<Territory> bombardate(
      final GameState data, final GamePlayer player, final int rounds) {
    final Set<Territory> out = new LinkedHashSet<>();
    final var all = data.getBattleRecordsList();
    if (all == null) {
      return out;
    }
    final int now = data.getSequence().getRound();
    for (final var e : all.getBattleRecordsMapCopy().entrySet()) {
      if (e.getKey() == null || e.getKey() < now - rounds || e.getValue() == null) {
        continue;
      }
      for (final BattleRecord b : BattleRecords.getAllRecords(e.getValue())) {
        final Territory site = campo(b, "battleSite");
        final GamePlayer att = campo(b, "attacker");
        final IBattle.BattleType type = campo(b, "battleType");
        if (site != null
            && att != null
            && type != null
            && type.isBombingRun()
            && player.isAtWar(att)) {
          out.add(site);
        }
      }
    }
    return out;
  }

  @SuppressWarnings("unchecked")
  private static <T> @Nullable T campo(final BattleRecord record, final String name) {
    try {
      final Field f = BattleRecord.class.getDeclaredField(name);
      f.setAccessible(true);
      return (T) f.get(record);
    } catch (final ReflectiveOperationException | RuntimeException e) {
      return null;
    }
  }

  private static List<Unit> propri(final Territory t, final GamePlayer player, final Config c) {
    return t.getMatches(u -> u.isOwnedBy(player) && u.getType().getName().equals(c.cacciaTipo()));
  }

  /** The purchase orders with the mandatory fighters added ({@code base} if none is needed). */
  public static Optional<ProPurchaseOrders> ordini(
      final ProData proData, final Optional<ProPurchaseOrders> base) {
    final GameState data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    if (!caccia(data, player)) {
      return base;
    }
    try {
      final Config c = Config.get();
      Minacciata target = null;
      int deficit = 0;
      for (final Minacciata m : minacciate(data, player)) {
        final int d = m.voluti() - m.presenti();
        if (d > deficit) {
          deficit = d;
          target = m;
        }
      }
      if (target == null) {
        return base;
      }
      final int n = Math.min(c.maxAcquistoTurno(), deficit);
      final ProPurchaseOrders.Mandatory m =
          new ProPurchaseOrders.Mandatory(
              c.cacciaTipo(), List.of(c.cacciaTipo()), n, target.territorio().getName());
      final JsonObject p = new JsonObject();
      p.addProperty("fabbrica", target.territorio().getName());
      p.addProperty("bombardieri_nemici", target.bombardieri());
      p.addProperty("voluti", target.voluti());
      p.addProperty("presenti", target.presenti());
      p.addProperty("ordinati", n);
      // the purchase may run on a copy of the game: the row waits for registraAcquisto (real game)
      IN_ATTESA.put(
          player.getName(),
          new String[] {
            p.toString(),
            "ordine di "
                + n
                + " caccia per "
                + target.territorio().getName()
                + " ("
                + target.bombardieri()
                + " bombardieri nemici in portata, voluti "
                + target.voluti()
                + ", presenti "
                + target.presenti()
                + ")"
          });
      if (base.isEmpty()) {
        return Optional.of(
            new ProPurchaseOrders(
                "caccia_intercettori", List.of(), List.of(m), List.of(), List.of(), 0));
      }
      final ProPurchaseOrders o = base.get();
      final List<ProPurchaseOrders.Mandatory> all = new ArrayList<>();
      all.add(m);
      all.addAll(o.mandatory());
      return Optional.of(
          new ProPurchaseOrders(
              o.label() + " + caccia_intercettori",
              o.mix(),
              List.copyOf(all),
              o.preferredPlacement(),
              o.stagingTerritories(),
              o.minimumShare()));
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] DIFESA AEREA, acquisto dei caccia: " + e);
      return base;
    }
  }

  /** The fighters in the threatened factories, up to the number wanted: out of Hard's attacks. */
  public static Set<Unit> trattenute(final ProData proData) {
    final GameState data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    if (!caccia(data, player)) {
      return Set.of();
    }
    final Config c = Config.get();
    final Set<Unit> out = new LinkedHashSet<>();
    for (final Minacciata m : minacciate(data, player)) {
      final List<Unit> here = propri(m.territorio(), player, c);
      out.addAll(here.subList(0, Math.min(m.voluti(), here.size())));
    }
    return out;
  }

  /**
   * Non-combat move (before Hard's): the fighters in each threatened factory stay up to the number
   * wanted; the missing ones come from the own fighters on land that reach it this turn (nearest
   * first, never from another threatened factory's share). Returns the units to hold.
   */
  public static Set<Unit> posiziona(final ProData proData, final IMoveDelegate del) {
    return posiziona(proData, del, Set.of());
  }

  /** {@code busy}: planes with another task this turn. */
  static Set<Unit> posiziona(final ProData proData, final IMoveDelegate del, final Set<Unit> busy) {
    final Set<Unit> held = new LinkedHashSet<>();
    final GameState data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    if (!caccia(data, player)) {
      return held;
    }
    try {
      final Config c = Config.get();
      final List<Minacciata> threatened = minacciate(data, player);
      if (threatened.isEmpty()) {
        return held;
      }
      for (final Minacciata m : threatened) {
        final List<Unit> here = propri(m.territorio(), player, c);
        held.addAll(here.subList(0, Math.min(m.voluti(), here.size())));
      }
      final java.util.function.Predicate<Territory> air =
          ProMatches.territoryCanMoveAirUnits(data, player, false);
      final JsonArray moves = new JsonArray();
      int moved = 0;
      for (final Minacciata m : threatened) {
        int missing = m.voluti() - Math.min(m.voluti(), m.presenti());
        if (missing <= 0) {
          continue;
        }
        final List<Unit> candidates = new ArrayList<>();
        final Map<Unit, Territory> at = new LinkedHashMap<>();
        for (final Territory x : data.getMap().getTerritories()) {
          if (x.isWater() || x.equals(m.territorio())) {
            continue;
          }
          for (final Unit u : propri(x, player, c)) {
            if (!held.contains(u) && !busy.contains(u) && u.getMovementLeft().signum() > 0) {
              candidates.add(u);
              at.put(u, x);
            }
          }
        }
        candidates.sort(
            Comparator.comparingInt(
                (Unit u) -> {
                  final int d = data.getMap().getDistance(at.get(u), m.territorio());
                  return d < 0 ? Integer.MAX_VALUE : d;
                }));
        for (final Unit u : candidates) {
          if (missing <= 0) {
            break;
          }
          final Optional<Route> r =
              data.getMap().getRouteForUnit(at.get(u), m.territorio(), air, u, player);
          if (r.isEmpty() || r.get().numberOfSteps() > u.getMovementLeft().intValue()) {
            continue;
          }
          if (del.performMove(new MoveDescription(List.of(u), r.get())).isEmpty()) {
            held.add(u);
            missing--;
            moved++;
            final JsonObject o = new JsonObject();
            o.addProperty("da", at.get(u).getName());
            o.addProperty("a", m.territorio().getName());
            moves.add(o);
          }
        }
      }
      final JsonObject p = new JsonObject();
      final JsonArray fs = new JsonArray();
      for (final Minacciata m : threatened) {
        final JsonObject o = new JsonObject();
        o.addProperty("fabbrica", m.territorio().getName());
        o.addProperty("bombardieri_nemici", m.bombardieri());
        o.addProperty("voluti", m.voluti());
        o.addProperty("presenti_prima", m.presenti());
        fs.add(o);
      }
      p.add("fabbriche", fs);
      p.add("spostati", moves);
      p.addProperty("trattenuti", held.size());
      registra(
          data,
          player,
          TIPO_CACCIA,
          "CACCIA_POSIZIONE",
          "caccia alle fabbriche minacciate: " + held.size() + " (spostati " + moved + ")",
          p);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] DIFESA AEREA, caccia nel non combattimento: " + e);
    }
    return held;
  }

  /**
   * Pure rule: take off when the expected TUV taken from the attackers (hits on the cheapest
   * attackers first, plus the damage avoided for each bomber shot down) is at least {@code
   * threshold} x the expected TUV of the own fighters lost (cheapest first).
   */
  static boolean decolla(
      final double ourHits,
      final List<Integer> attackerCosts,
      final List<Boolean> attackerBomber,
      final double theirHits,
      final List<Integer> ourCosts,
      final double damageAvoided,
      final double threshold) {
    double gain = 0;
    for (int i = 0; i < attackerCosts.size(); i++) {
      final double share = Math.min(1, Math.max(0, ourHits - i));
      gain += share * (attackerCosts.get(i) + (attackerBomber.get(i) ? damageAvoided : 0));
    }
    double loss = 0;
    for (int i = 0; i < ourCosts.size(); i++) {
      loss += Math.min(1, Math.max(0, theirHits - i)) * ourCosts.get(i);
    }
    return gain > 0 && gain >= threshold * loss;
  }

  /**
   * The interceptors launched at {@code t} from {@code possible}: all the allowed ones or none
   * (null), by {@link #decolla}. Empty when the switch is off (the caller keeps Hard's answer).
   */
  public static Optional<Collection<Unit>> intercetta(
      final GameData data,
      final GamePlayer player,
      final Territory t,
      final Collection<Unit> possible) {
    if (!caccia(data, player) || possible.isEmpty()) {
      return Optional.empty();
    }
    try {
      final Config c = Config.get();
      final var costs = new TuvCostsCalculator().getCostsForTuv(player);
      final int sides = Math.max(1, data.getDiceSides());
      final int max = AirBattle.getMaxInterceptionCount(t, possible);
      final List<Unit> ours =
          possible.stream()
              .sorted(
                  Comparator.comparingInt(
                          (Unit u) -> u.getUnitAttachment().getAirDefense(u.getOwner()))
                      .reversed())
              .limit(max)
              .toList();
      final List<Unit> attackers =
          t.getMatches(Matches.unitIsAir().and(u -> player.isAtWar(u.getOwner())));
      if (attackers.isEmpty()) {
        return Optional.empty();
      }
      double ourHits = 0;
      for (final Unit u : ours) {
        ourHits += (double) u.getUnitAttachment().getAirDefense(u.getOwner()) / sides;
      }
      double theirHits = 0;
      for (final Unit u : attackers) {
        theirHits += (double) u.getUnitAttachment().getAirAttack(u.getOwner()) / sides;
      }
      final List<Unit> att = new ArrayList<>(attackers);
      att.sort(Comparator.comparingInt((Unit u) -> cost(costs, u.getType())));
      final List<Integer> attCosts = att.stream().map(u -> cost(costs, u.getType())).toList();
      final List<Boolean> attBomber =
          att.stream().map(u -> Matches.unitIsStrategicBomber().test(u)).toList();
      final List<Integer> ourCosts =
          ours.stream().map(u -> cost(costs, u.getType())).sorted().toList();
      final boolean go =
          decolla(
              ourHits,
              attCosts,
              attBomber,
              theirHits,
              ourCosts,
              c.dannoEvitato(),
              c.sogliaDecollo());
      final JsonObject p = new JsonObject();
      p.addProperty("territorio", t.getName());
      p.addProperty("intercettori", ours.size());
      p.addProperty("attaccanti", attackers.size());
      p.addProperty("bombardieri", attBomber.stream().filter(b -> b).count());
      p.addProperty("colpi_nostri", LeveAlleatiForti.r1(ourHits));
      p.addProperty("colpi_loro", LeveAlleatiForti.r1(theirHits));
      p.addProperty("decollo", go);
      registra(
          data,
          player,
          TIPO_DECOLLO,
          go ? "CACCIA_DECOLLO" : "CACCIA_A_TERRA",
          (go ? "intercettano " : "restano a terra ")
              + ours.size()
              + " caccia in "
              + t.getName()
              + " contro "
              + attackers.size()
              + " aerei",
          p);
      return Optional.of(go ? new ArrayList<>(ours) : List.of());
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] DIFESA AEREA, intercettazione: " + e);
      return Optional.empty();
    }
  }

  private static int cost(
      final org.triplea.java.collections.IntegerMap<UnitType> costs, final UnitType t) {
    final int c = costs.getInt(t);
    return c > 0 ? c : 10;
  }

  // ================================================================================ register

  /** The fighters' order of the turn, per nation, waiting for the real game's register. */
  private static final Map<String, String[]> IN_ATTESA = new ConcurrentHashMap<>();

  /**
   * After the real purchase: the row of the fighters ordered (written on the real game, not on the
   * purchase's copy, which has a diary folder of its own). Never throws.
   */
  public static void registraAcquisto(final GameState data, final GamePlayer player) {
    final String[] row = IN_ATTESA.remove(player.getName());
    if (row == null) {
      return;
    }
    try {
      registra(
          data,
          player,
          TIPO_CACCIA,
          "CACCIA_ACQUISTO",
          row[1],
          JsonParser.parseString(row[0]).getAsJsonObject());
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] DIFESA AEREA, registro acquisto: " + e);
    }
  }

  private static void registra(
      final GameState data,
      final GamePlayer player,
      final String tipo,
      final String codice,
      final String frase,
      final JsonObject parametri) {
    try {
      final int round = data.getSequence().getRound();
      RegistroDecisioni.scrivi(
          data,
          RegistroDecisioni.decisione(
              "R" + round + "-" + player.getName() + "-" + tipo + "-" + SEQ.incrementAndGet(),
              round,
              player.getName(),
              tipo,
              new JsonArray(),
              codice,
              codice,
              frase,
              parametri));
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] DIFESA AEREA, registro: " + e);
    }
  }
}
