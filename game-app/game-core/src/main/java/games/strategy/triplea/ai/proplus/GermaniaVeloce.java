package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonObject;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.data.ProPlaceTerritory;
import games.strategy.triplea.ai.pro.data.ProPurchaseOption;
import games.strategy.triplea.ai.pro.data.ProPurchaseOptionMap;
import games.strategy.triplea.ai.pro.data.ProPurchaseTerritory;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.ai.pro.util.ProPurchaseValidationUtils;
import games.strategy.triplea.delegate.Matches;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * Step P16 (A, switch {@link StrategaInterruttori#GERMANIA_VELOCE}): Germany buys mostly fast land
 * units. In every German purchase from round 1 while the Russian capital is Russian, of the PUs
 * spent in land units a share Q (percent, {@link LeveP16#quota}) goes to armour and mechanized
 * infantry (at least one armour every two mechanized infantry, unless the PUs aren't enough); the
 * rest stays as Hard (and the commitment's orders) decided. Sea and air units are never touched.
 *
 * <p>Applied to the whole purchase at its end ({@link
 * games.strategy.triplea.ai.pro.ProTuning#reviewPurchase}): the slow land units bought (the ones
 * nearest to the Russian front first, the dearest first) are taken away and fast units bought with
 * their PUs and the PUs left, placed in the factory nearest to the Russian front with room. Threat:
 * when the best enemy attack next turn (Hard's estimate, amphibious and bombarding units included)
 * on one of the data's own territories (Germany, Western Germany, France) wins {@code >=} the
 * threshold against the units there, the units Hard bought there that bring it under the threshold
 * (best defense per PU first) are kept as they are and the share applies to the other land PUs; if
 * even all of them are not enough, the share is suspended for the turn.
 */
public final class GermaniaVeloce {
  private GermaniaVeloce() {}

  /** The state of the turn, kept in the tuning: the calculator and the last outcome. */
  public static final class Stato {
    @Nullable ProOddsCalculator calc;
    @Nullable Esito esito;

    /** The defenders of each threat territory at the start of the turn (real board), by id. */
    final Map<String, Set<java.util.UUID>> difensori = new HashMap<>();

    boolean annotato;

    void pulisci() {
      calc = null;
      esito = null;
      difensori.clear();
      annotato = false;
    }

    /**
     * Notes the defenders of the threat territories on the real board, before Hard's simulated
     * combat move moves them out (the threat is then estimated on the units that stay to defend).
     */
    void inizio(final GameState data, final GamePlayer player) {
      difensori.clear();
      annotato = true;
      for (final String name : LeveP16.Config.get().territoriMinaccia()) {
        final Territory t = data.getMap().getTerritoryOrNull(name);
        // only the territories already Germany's (not one the simulated combat move takes)
        if (t != null && t.isOwnedBy(player)) {
          final Set<java.util.UUID> ids = new HashSet<>();
          t.getMatches(Matches.isUnitAllied(player)).forEach(u -> ids.add(u.getId()));
          difensori.put(name, ids);
        }
      }
    }
  }

  /** The outcome of one purchase: the register's code and parameters. */
  record Esito(String codice, JsonObject parametri) {}

  /** The switch is on for Germany and the Russian capital is still Russian. */
  static boolean attivo(@Nullable final GameState data, @Nullable final GamePlayer player) {
    if (data == null
        || !LeveP16.attivaGermania(data, player, StrategaInterruttori.GERMANIA_VELOCE)) {
      return false;
    }
    final LeveP16.Config c = LeveP16.Config.get();
    final Territory moscow = data.getMap().getTerritoryOrNull(c.capitaleRussa());
    return moscow == null || c.russia().equals(moscow.getOwner().getName());
  }

  /**
   * The defenders at the start of the turn (by id, on this copy); without a note, the units now.
   */
  private static List<Unit> difensoriInizio(
      final GameState data, final Stato stato, final Territory t, final GamePlayer player) {
    final Set<java.util.UUID> ids = stato.difensori.get(t.getName());
    if (ids == null) {
      return new ArrayList<>(t.getMatches(Matches.isUnitAllied(player)));
    }
    final List<Unit> out = new ArrayList<>();
    for (final java.util.UUID id : ids) {
      final Unit u = data.getUnits().get(id);
      if (u != null) {
        out.add(u);
      }
    }
    return out;
  }

  /** One land unit bought: where it is placed. */
  private record Acquisto(ProPurchaseTerritory pt, ProPlaceTerritory ppt, Unit unit, int cost) {}

  /**
   * Reviews the purchase of {@code proData}'s nation (Germany) in place; true if it changed. The
   * outcome is kept in {@code stato} for the register (written on the real game afterwards).
   */
  static boolean rivedi(
      final ProData proData,
      final Stato stato,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final ProPurchaseOptionMap options,
      final int remainingPus) {
    final GameState data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    if (stato.calc == null || !attivo(data, player)) {
      return false;
    }
    final LeveP16.Config c = LeveP16.Config.get();
    final double quota = LeveP16.quota(data, player);
    final Map<UnitType, ProPurchaseOption> byType = new HashMap<>();
    for (final ProPurchaseOption ppo : options.getAllOptions()) {
      if (ppo.getQuantity() == 1) {
        byType.putIfAbsent(ppo.getUnitType(), ppo);
      }
    }
    final UnitType armour = data.getUnitTypeList().getUnitType(c.carro()).orElse(null);
    final UnitType mech = data.getUnitTypeList().getUnitType(c.meccanizzata()).orElse(null);
    if (armour == null
        || mech == null
        || !byType.containsKey(armour)
        || !byType.containsKey(mech)) {
      return false;
    }
    final Set<UnitType> fast = Set.of(armour, mech);
    final Predicate<Unit> land =
        Matches.unitIsLand()
            .and(Matches.unitIsNotInfrastructure())
            .and(Matches.unitIsAaForAnything().negate());
    final List<Unit> unplaced = new ArrayList<>(player.getUnits());
    final List<Acquisto> bought = new ArrayList<>();
    for (final ProPurchaseTerritory pt : purchaseTerritories.values()) {
      for (final ProPlaceTerritory ppt : pt.getCanPlaceTerritories()) {
        if (ppt.getTerritory().isWater()) {
          continue;
        }
        for (final Unit u : ppt.getPlaceUnits()) {
          final ProPurchaseOption ppo = byType.get(u.getType());
          if (land.test(u) && ppo != null && !unplaced.contains(u)) {
            bought.add(new Acquisto(pt, ppt, u, ppo.getCost()));
          }
        }
      }
    }
    final JsonObject par = new JsonObject();
    par.addProperty("q", quota);
    par.addProperty("pu_avanzo_hard", remainingPus);

    // the threat: the defense Hard bought there that brings the enemy under the threshold is kept
    final Set<Unit> kept = new HashSet<>();
    boolean threat = false;
    boolean insufficient = false;
    double worst = 0;
    String worstName = "";
    final JsonObject wins = new JsonObject();
    for (final String name : c.territoriMinaccia()) {
      final Territory t = data.getMap().getTerritoryOrNull(name);
      if (t == null
          || !t.isOwnedBy(player)
          || (stato.annotato && !stato.difensori.containsKey(name))) {
        continue;
      }
      final LeveItalia.Minaccia m = LeveItalia.minaccia(proData, stato.calc, t);
      final List<Unit> here = difensoriInizio(data, stato, t, player);
      final double win = LeveItalia.vittoria(proData, stato.calc, t, m, here);
      wins.addProperty(name, LeveP16.r1(win));
      if (win > worst || worstName.isEmpty()) {
        worst = win;
        worstName = name;
      }
      if (!LeveP16.minacciata(win, c.sogliaMinaccia())) {
        continue;
      }
      threat = true;
      final List<Acquisto> inT =
          new ArrayList<>(bought.stream().filter(b -> b.ppt().getTerritory().equals(t)).toList());
      inT.sort(
          Comparator.comparingDouble(
                  (Acquisto b) -> -byType.get(b.unit().getType()).getDefense() / b.cost())
              .thenComparing(b -> b.unit().getType().getName()));
      final int k =
          LeveItalia.minimo(
              n -> {
                final List<Unit> def = new ArrayList<>(here);
                inT.subList(0, Math.min(n, inT.size())).forEach(b -> def.add(b.unit()));
                return LeveItalia.vittoria(proData, stato.calc, t, m, def);
              },
              inT.size(),
              c.sogliaMinaccia());
      if (k > inT.size()) {
        insufficient = true;
        inT.forEach(b -> kept.add(b.unit()));
      } else {
        inT.subList(0, k).forEach(b -> kept.add(b.unit()));
      }
    }
    par.addProperty("minaccia", threat);
    par.addProperty("territorio", worstName);
    par.addProperty("vittoria_pct", LeveP16.r1(worst));
    par.add("vittorie", wins);
    par.addProperty("difesa_insufficiente", insufficient);
    par.addProperty(
        "pu_difesa",
        bought.stream().filter(b -> kept.contains(b.unit())).mapToInt(Acquisto::cost).sum());

    // the share before (Hard and the commitment's orders), on the land PUs out of the defense
    final List<Acquisto> free =
        new ArrayList<>(bought.stream().filter(b -> !kept.contains(b.unit())).toList());
    int landPus = free.stream().mapToInt(Acquisto::cost).sum();
    int fastPus =
        free.stream().filter(b -> fast.contains(b.unit().getType())).mapToInt(Acquisto::cost).sum();
    int armours = (int) free.stream().filter(b -> b.unit().getType().equals(armour)).count();
    int mechs = (int) free.stream().filter(b -> b.unit().getType().equals(mech)).count();
    par.addProperty("pu_terra_hard", landPus);
    par.addProperty("pu_veloci_hard", fastPus);
    par.addProperty("quota_hard_pct", LeveP16.r1(landPus == 0 ? 0 : 100.0 * fastPus / landPus));

    final Map<String, Integer> removed = new TreeMap<>();
    final Map<String, Integer> added = new TreeMap<>();
    int pool = Math.max(0, remainingPus);
    boolean changed = false;
    if (!insufficient) {
      final Territory moscow = data.getMap().getTerritoryOrNull(c.capitaleRussa());
      final Map<Territory, Integer> dist = new HashMap<>();
      final java.util.function.ToIntFunction<Territory> front =
          t ->
              dist.computeIfAbsent(
                  t,
                  k -> {
                    if (moscow == null) {
                      return 0;
                    }
                    final int d = data.getMap().getDistance(k, moscow, Matches.territoryIsLand());
                    return d < 0 ? 1000 : d;
                  });
      final List<Acquisto> removable =
          new ArrayList<>(free.stream().filter(b -> !fast.contains(b.unit().getType())).toList());
      removable.sort(
          Comparator.comparingInt((Acquisto b) -> front.applyAsInt(b.ppt().getTerritory()))
              .thenComparing(Comparator.comparingInt(Acquisto::cost).reversed())
              .thenComparing(b -> b.ppt().getTerritory().getName()));
      final List<ProPurchaseTerritory> factories = new ArrayList<>(purchaseTerritories.values());
      factories.sort(
          Comparator.comparingInt((ProPurchaseTerritory pt) -> front.applyAsInt(pt.getTerritory()))
              .thenComparing(pt -> pt.getTerritory().getName()));
      final int armourCost = byType.get(armour).getCost();
      final int mechCost = byType.get(mech).getCost();
      final Map<UnitType, Integer> cheapestRemoved = new LinkedHashMap<>();
      int guard = 0;
      while (!LeveP16.quotaRaggiunta(fastPus, landPus, quota) && guard++ < 500) {
        final boolean wantArmour = LeveP16.prossimoCarro(armours, mechs, c.meccanizzatePerCarro());
        UnitType next = wantArmour ? armour : mech;
        if (wantArmour && pool < armourCost && pool >= mechCost) {
          next = mech; // the PUs are not enough for the mix: the share decides
        }
        final int cost = next == armour ? armourCost : mechCost;
        if (pool >= cost) {
          final List<Unit> unit = byType.get(next).createTempUnits();
          final ProPlaceTerritory where = posto(proData, factories, unit);
          if (where != null) {
            where.getPlaceUnits().addAll(unit);
            pool -= cost;
            landPus += cost;
            fastPus += cost;
            if (next == armour) {
              armours++;
            } else {
              mechs++;
            }
            added.merge(next.getName(), 1, Integer::sum);
            changed = true;
            continue;
          }
        }
        if (removable.isEmpty()) {
          break;
        }
        final Acquisto r = removable.remove(0);
        r.ppt().getPlaceUnits().remove(r.unit());
        pool += r.cost();
        landPus -= r.cost();
        removed.merge(r.unit().getType().getName(), 1, Integer::sum);
        cheapestRemoved.putIfAbsent(r.unit().getType(), r.cost());
        changed = true;
      }
      // the PUs left: back in the cheapest slow unit taken away, while the share holds
      final UnitType refill =
          cheapestRemoved.entrySet().stream()
              .min(Map.Entry.comparingByValue())
              .map(Map.Entry::getKey)
              .orElse(null);
      if (refill != null) {
        final int cost = byType.get(refill).getCost();
        final List<ProPurchaseTerritory> home = new ArrayList<>(factories);
        java.util.Collections.reverse(home);
        while (pool >= cost && LeveP16.quotaRaggiunta(fastPus, landPus + cost, quota)) {
          final List<Unit> unit = byType.get(refill).createTempUnits();
          final ProPlaceTerritory where = posto(proData, home, unit);
          if (where == null) {
            break;
          }
          where.getPlaceUnits().addAll(unit);
          pool -= cost;
          landPus += cost;
          removed.merge(refill.getName(), -1, Integer::sum);
        }
      }
    }
    par.addProperty("pu_terra", landPus);
    par.addProperty("pu_veloci", fastPus);
    par.addProperty(
        "quota_realizzata_pct", LeveP16.r1(landPus == 0 ? 0 : 100.0 * fastPus / landPus));
    par.addProperty("carri", armours);
    par.addProperty("meccanizzate", mechs);
    final JsonObject rem = new JsonObject();
    removed.forEach(rem::addProperty);
    par.add("tolte", rem);
    final JsonObject add = new JsonObject();
    added.forEach(add::addProperty);
    par.add("aggiunte", add);
    par.addProperty("pu_rimasti", pool);
    final String code =
        insufficient ? "P16_VELOCE_SOSPESA" : threat ? "P16_VELOCE_MINACCIA" : "P16_VELOCE";
    stato.esito = new Esito(code, par);
    ProLogger.info(
        "[Pro+] P16 germania_veloce: "
            + code
            + " minaccia "
            + (threat ? worstName + " " + LeveP16.r1(worst) + "%" : "no")
            + ", quota "
            + LeveP16.r1(landPus == 0 ? 0 : 100.0 * fastPus / landPus)
            + "% di "
            + landPus
            + " PU (Q "
            + quota
            + "), tolte "
            + removed
            + ", aggiunte "
            + added);
    return changed;
  }

  /** The land place territory with room for {@code units}, nearest to the Russian front first. */
  private static @Nullable ProPlaceTerritory posto(
      final ProData proData, final List<ProPurchaseTerritory> factories, final List<Unit> units) {
    for (final ProPurchaseTerritory pt : factories) {
      if (pt.getRemainingUnitProduction() < units.size()) {
        continue;
      }
      for (final ProPlaceTerritory ppt : pt.getCanPlaceTerritories()) {
        if (ppt.getTerritory().isWater() || !ppt.getTerritory().equals(pt.getTerritory())) {
          continue;
        }
        if (ProPurchaseValidationUtils.canUnitsBePlaced(
            proData, units, proData.getPlayer(), ppt.getTerritory(), pt.getTerritory(), false)) {
          return ppt;
        }
      }
    }
    return null;
  }

  /** The register's row of the purchase, on the real game (after the purchase). */
  static void registra(final GameState data, final GamePlayer player, final Stato stato) {
    final Esito e = stato.esito;
    stato.pulisci();
    if (e == null) {
      return;
    }
    LeveP16.registra(
        data,
        player,
        LeveP16.TIPO_VELOCE,
        e.codice(),
        "germania_veloce: quota " + e.parametri().get("quota_realizzata_pct").getAsDouble() + "%",
        e.parametri());
  }
}
