package games.strategy.triplea.ai.pro;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.properties.GameProperties;
import games.strategy.triplea.Properties;
import games.strategy.triplea.ai.pro.data.ProBattleResult;
import games.strategy.triplea.ai.pro.data.ProOtherMoveOptions;
import games.strategy.triplea.ai.pro.data.ProPurchaseOptionMap;
import games.strategy.triplea.ai.pro.data.ProPurchaseTerritory;
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.BiPredicate;

/**
 * The Pro AI numbers that a variant of the AI may change. Every default returns exactly the value
 * the Pro AI ("Hard (AI)" and "Hard Beta (AI)") used before these numbers were moved here, so
 * {@link #DEFAULT} keeps the Pro AI's behavior.
 *
 * <p>Read by {@link ProData}, which every Pro AI module already receives.
 */
public interface ProTuning {
  ProTuning DEFAULT = new ProTuning() {};

  /** Win% an attack should reach, and a defense should deny the enemy (as 100 - this). */
  default double winPercentage(final boolean lowLuck) {
    return lowLuck ? 95 : 90;
  }

  /** Lowest win% worth considering (attacks), and the enemy win% a defense can accept. */
  default double minWinPercentage(final boolean lowLuck) {
    return lowLuck ? 75 : 65;
  }

  /**
   * Win% the combat move plans its attacks to reach. Defaults to {@code winPercentage}, the
   * threshold shared with defense, purchase and scramble.
   */
  default double attackWinPercentage(
      final GameState data, final GamePlayer player, final double winPercentage) {
    return winPercentage;
  }

  /** Lowest win% at which the combat move keeps an attack. Defaults to {@code minWinPercentage}. */
  default double attackMinWinPercentage(
      final GameState data, final GamePlayer player, final double minWinPercentage) {
    return minWinPercentage;
  }

  /**
   * Win% the combat move plans the attack on {@code target} to reach. Defaults to {@code
   * attackWinPercentage}, the same for every target ({@link #attackWinPercentage}).
   */
  default double targetAttackWinPercentage(
      final ProData proData, final Territory target, final double attackWinPercentage) {
    return attackWinPercentage;
  }

  /**
   * Lowest win% at which the combat move keeps the attack on {@code target}. Defaults to {@code
   * attackMinWinPercentage}, the same for every target ({@link #attackMinWinPercentage}).
   */
  default double targetAttackMinWinPercentage(
      final ProData proData, final Territory target, final double attackMinWinPercentage) {
    return attackMinWinPercentage;
  }

  /**
   * Highest {@link #targetAttackWinPercentage} of any target. Must be at least every value it can
   * return. Defaults to {@code attackWinPercentage}.
   */
  default double attackWinPercentageCeiling(
      final ProData proData, final double attackWinPercentage) {
    return attackWinPercentage;
  }

  /**
   * Points the strategy plan adds to the combat move's priority of {@code target} (before the
   * priority's multipliers). 0 by default: Hard and Hard Beta follow no plan.
   */
  default double attackPriorityPlanBonus(final ProData proData, final Territory target) {
    return 0;
  }

  /**
   * Whether an amphibious attack is dropped when enemy air can scramble into its unload zone and
   * sink the transports with their cargo. Only Hard Beta by default.
   */
  default boolean checksLandingScramble(final boolean beta) {
    return beta;
  }

  /** As {@link #checksLandingScramble(boolean)}, for the game and nation of {@code proData}. */
  default boolean checksLandingScramble(final ProData proData) {
    return checksLandingScramble(proData.isBeta());
  }

  /**
   * Whether a strafing attack (to weaken the defenders for an ally, see {@code
   * ProTerritoryManager}) with units landing from transports is dropped at {@code winPercentage}
   * with the units assigned: landed units cannot retreat, so they fight to the end. Never by
   * default: Hard and Hard Beta keep every strafe.
   */
  default boolean dropsAmphibiousStrafe(
      final ProData proData, final Territory target, final double winPercentage) {
    return false;
  }

  /** Whether territories are worth more for their victory cities. Only Hard Beta by default. */
  default boolean valuesVictoryCities(final boolean beta) {
    return beta;
  }

  /** Whether the game has a win condition that counts victory cities. */
  default boolean hasVictoryCityWinCondition(final GameProperties props) {
    return Properties.getTotalVictory(props)
        || Properties.getHonorableSurrender(props)
        || Properties.getProjectionOfPower(props);
  }

  /** PUs a victory city is worth when victory cities are valued. */
  default double victoryCityValue() {
    return 5;
  }

  /**
   * Points a victory city adds to the score the combat move ranks its attack targets by, when
   * victory cities are valued ({@link #valuesVictoryCities}, {@link #hasVictoryCityWinCondition}).
   * 0 by default: Hard and Hard Beta rank targets without victory cities.
   */
  default double attackPriorityVictoryCityWeight() {
    return 0;
  }

  /**
   * Whether the combat move keeps a landing that "Hard (AI)" drops because its transports are
   * exposed: 0.75 × {@code enemyTuvSwing} (TUV the enemy is expected to win against the transports)
   * is more than {@code attackValue} (battle TUV swing plus production). Returns why it is kept, or
   * empty to drop it as Hard does. Empty by default.
   */
  default Optional<String> keepsLandingWithExposedTransports(
      final ProData proData,
      final Territory territory,
      final double winPercentage,
      final double enemyTuvSwing,
      final double attackValue) {
    return Optional.empty();
  }

  /**
   * A tuning's own check of a planned landing's transports, in place of "Hard (AI)"'s "transports
   * exposed" rule (and of {@link #keepsLandingWithExposedTransports}): {@code unloadZones} are the
   * sea zones the transports and bombarding ships end their move in, with those units; {@code
   * moving} every unit the combat move uses; {@code battle} the landing's battle with the units
   * assigned; {@code conquestValue} what taking the territory is worth; {@code lostToScramble}
   * whether enemy air scrambling into a zone would beat the units there. Empty by default: Hard's
   * rule.
   */
  default Optional<ProLandingTransports> checksLandingTransports(
      final ProData proData,
      final ProOddsCalculator calc,
      final ProTerritory landing,
      final Map<Territory, List<Unit>> unloadZones,
      final ProOtherMoveOptions enemyAttackOptions,
      final Collection<Unit> moving,
      final ProBattleResult battle,
      final double conquestValue,
      final BiPredicate<Territory, Collection<Unit>> lostToScramble) {
    return Optional.empty();
  }

  /**
   * The sea zone a tuning chose for {@code transport} to unload from onto {@code target} in the
   * combat move ({@link ProLandingTransports#unloadZones}), if any. Empty by default: Hard's route.
   */
  default Optional<Territory> unloadZone(
      final ProData proData, final Unit transport, final Territory target) {
    return Optional.empty();
  }

  /**
   * Whether the combat move keeps a landing that "Hard (AI)" drops in its last check (called after
   * {@link #keepsAttackNotWorthIt} found no reason) because allies are expected to reinforce the
   * territory before the enemy's counter-attack. {@code holders} are the land units left after the
   * battle, {@code attack} the planned attack (its max enemy units are the counter-attack). Returns
   * why it is kept, or empty to drop it as Hard does. Empty by default.
   */
  /**
   * Whether the combat move drops a planned landing (not a strafe) in its last check, also one
   * "Hard (AI)" would keep. {@code holders} are the land units left after the battle, {@code
   * planned} the attacks still planned. Returns the drop reason (a short code), or empty to go on
   * as Hard does. Empty by default.
   */
  default Optional<String> dropsLanding(
      final ProData proData,
      final ProOddsCalculator calc,
      final ProTerritory attack,
      final ProAttackWorth worth,
      final Collection<Unit> holders,
      final Collection<ProTerritory> planned) {
    return Optional.empty();
  }

  /**
   * Whether the combat move drops a planned land attack that is neither a strafe nor a landing in
   * its last check, also one "Hard (AI)" would keep (Pro+, step 3d-2: while falling back, only
   * isolated enemy stacks are counter-attacked). Returns the drop reason (a short code), or empty
   * to go on as Hard does. Empty by default.
   */
  default Optional<String> dropsLandAttack(final ProData proData, final ProAttackWorth worth) {
    return Optional.empty();
  }

  /**
   * Whether the combat move drops {@code attack} (strafing or not) in its last check, because of
   * the units it takes away (Pro+, ATTACCHI CONCENTRATI). Returns the drop reason, or empty to go
   * on as Hard does. Empty by default.
   */
  default Optional<String> dropsWeakAttack(
      final ProData proData, final ProTerritory attack, final ProAttackWorth worth) {
    return Optional.empty();
  }

  default Optional<String> keepsBridgehead(
      final ProData proData,
      final ProOddsCalculator calc,
      final ProTerritory attack,
      final ProAttackWorth worth,
      final Collection<Unit> holders) {
    return Optional.empty();
  }

  /**
   * Whether the combat move keeps an attack that "Hard (AI)" drops in its last check because its
   * value is negative with the units assigned ({@link ProAttackWorth#negativeValue}; called only
   * when that is the sole reason). Returns why it is kept (a short code), or empty to drop it as
   * Hard does. Empty by default.
   */
  default Optional<String> keepsAttackNotWorthIt(
      final ProData proData, final ProAttackWorth worth) {
    return Optional.empty();
  }

  /**
   * Purchase orders of a strategy plan for {@code proData}'s player now (mix per category,
   * mandatory purchases, placement). Empty by default: Hard and Hard Beta buy as always.
   */
  default Optional<ProPurchaseOrders> purchaseOrders(final ProData proData) {
    return Optional.empty();
  }

  /**
   * A territory without a factory where the cheapest factory is bought after the urgent defense and
   * before the plan's orders (Pro+, step EGITTO UK). Empty by default: Hard decides by itself.
   */
  default Optional<Territory> orderedFactory(final ProData proData, final ProOddsCalculator calc) {
    return Optional.empty();
  }

  /**
   * Cap of the purchase orders in percent of the turn's PUs, applied after the Pro AI has bought
   * its own defense of threatened land with every PU it needs (Pro+ step C2-bis, only the "Pro+
   * Stratega LLM" player). Empty by default: Hard and Hard Beta buy as always.
   */
  default OptionalDouble strategyCapPercent(final ProData proData) {
    return OptionalDouble.empty();
  }

  /**
   * Territories the Pro AI's own defense leaves out or always tries to defend, in the purchase and
   * in the non-combat move (Pro+ step C2-bis, only the "Pro+ Stratega LLM" player). Empty by
   * default: Hard and Hard Beta defend as always.
   */
  default Optional<ProDefenseLists> defenseLists(final ProData proData) {
    return Optional.empty();
  }

  /**
   * Whether the purchase may buy defenders for the threatened {@code t}. Always by default: Hard
   * and Hard Beta defend every place territory worth it.
   */
  default boolean buysDefenders(final ProData proData, final Territory t) {
    return true;
  }

  /**
   * Staging orders of a strategy plan for {@code proData}'s player now (where the non-combat move
   * gathers the units not needed for defense). Empty by default: Hard and Hard Beta move as always.
   */
  default Optional<ProStagingOrders> stagingOrders(final ProData proData) {
    return Optional.empty();
  }

  /**
   * Pro+ step P12: whether the Pro purchase buys sea units of its own (sea defense and the sea
   * step) after the plan's orders. True by default: Hard and Hard Beta as always.
   */
  default boolean buysOwnSeaUnits(final ProData proData) {
    return true;
  }

  /**
   * Pro+ step PRESSIONE A OVEST: whether the Pro purchase buys new transports in its sea step (the
   * cargo of the transports already there is bought anyway). True by default: Hard and Hard Beta as
   * always.
   */
  default boolean buysNewTransports(final ProData proData) {
    return true;
  }

  /**
   * Pro+ step TETTO TRASPORTI (23/12): how many new transports the sea step may buy this turn at
   * most. No limit by default: Hard and Hard Beta as always.
   */
  default int maxNewTransports(final ProData proData) {
    return Integer.MAX_VALUE;
  }

  /**
   * Pro+ step TETTO TRASPORTI (23/12): at the cap of {@link #maxNewTransports}, the cargo of troops
   * that may wait on the coast; the sea step buys up to it. Never read without a cap.
   */
  default int maxWaitingCargo(final ProData proData) {
    return 0;
  }

  /**
   * Pro+ step TETTO TRUPPE (23/12): whether the sea step buys a new transport only for troops left
   * on the coast once the returning transports ({@link #returningCargo}) are filled, and troops
   * otherwise. False by default: Hard and Hard Beta as always.
   */
  default boolean transportsFollowTroops(final ProData proData) {
    return false;
  }

  /**
   * Pro+ step TETTO TRUPPE (23/12): the cargo of the empty transports on their way back to {@code
   * ports}, not in them yet. Read only with {@link #transportsFollowTroops}.
   */
  default int returningCargo(final ProData proData, final Set<Territory> ports) {
    return 0;
  }

  /**
   * Enemy win% above which the non-combat move keeps units in, or brings units back to, each own
   * capital ({@link ProCapitalGuard}), and above which a factory or capital may take more than the
   * defense share a plan leaves ({@link ProPurchaseOrders#minimumShare}). Empty by default: Hard
   * and Hard Beta have no such guard.
   */
  default OptionalDouble capitalGuardThreshold(final ProData proData) {
    return OptionalDouble.empty();
  }

  /**
   * Whether the politics phase declares war on {@code enemy} (step 3b-ter). {@link
   * ProWarDecision#HARD} by default: the Pro AI's own random rule.
   */
  default ProWarDecision warDecision(final ProData proData, final GamePlayer enemy) {
    return ProWarDecision.HARD;
  }

  /**
   * Whether the politics phase may choose {@code action} (Pro+ step P7: no war on the true
   * neutrals). Always by default: Hard and Hard Beta choose among every valid action.
   */
  default boolean allowsPoliticalAction(
      final ProData proData,
      final games.strategy.triplea.attachments.PoliticalActionAttachment action) {
    return true;
  }

  /**
   * Whether the combat move leaves {@code target} out of its attack options (Pro+ step P7: the land
   * of the true neutrals). Never by default.
   */
  default boolean excludesAttackTarget(final ProData proData, final Territory target) {
    return false;
  }

  /**
   * Own territories that keep at least this many land units after the non-combat move (territory
   * name → units). None by default.
   */
  default Map<String, Integer> minimumGarrisons(final ProData proData) {
    return Map.of();
  }

  /**
   * The players whose units can really attack {@code player}'s territories before its next turn,
   * each with why (Pro+, step 3c: at war, war the plan declares, war the map lets them declare).
   * Empty by default: the Pro AI counts every player not allied to {@code player}, as if at war.
   */
  default Optional<Map<GamePlayer, String>> realEnemies(
      final ProData proData, final GamePlayer player) {
    return Optional.empty();
  }

  /**
   * Whether a plan's minimum garrison of {@code territory} applies this turn: {@code
   * landingEnemies} are the enemy units that can land there before the next turn (from transports
   * in range). Always by default (step 3b-ter garrisons were fixed).
   */
  default boolean garrisonNeeded(
      final ProData proData, final Territory territory, final List<Unit> landingEnemies) {
    return true;
  }

  /**
   * Units the non-combat move must leave where they are: moved or kept in place before it by a
   * plan's amphibious operations (Pro+, step OPERAZIONI ANFIBIE: transports, their cargo and
   * escorts). They still count as defenders where they are. None by default.
   */
  default Set<Unit> heldUnits(final ProData proData) {
    return Set.of();
  }

  /**
   * Units the non-combat move never loads on a transport (Pro+, GUARNIGIONI FERME: the units held
   * by {@link #heldUnits}, which the choice of the cargo by territory would take). None by default.
   */
  default Set<Unit> unloadableHeldUnits(final ProData proData) {
    return Set.of();
  }

  /**
   * Units the combat move must not use: already sent into a battle before it by a hand-written
   * joint operation (Pro+, step PROVA DI VALORE). None by default.
   */
  default Set<Unit> combatHeldUnits(final ProData proData) {
    return Set.of();
  }

  /**
   * Called once the plan's purchase orders were bought ({@link ProPlanPurchase}): what was bought
   * and where it will be placed (Pro+, step R2c: the units of an operation are followed exactly).
   * Nothing by default; Hard never gives orders.
   */
  default void purchaseOrdersBought(
      final ProData proData,
      final ProPurchaseOrders orders,
      final ProPurchaseOrders.Result result) {}

  /**
   * Called once at the end of the purchase, before the production rules are bought: a variant may
   * change the land units to place (Pro+, step P16: Germany's share of fast units). {@code
   * remainingPus} are the PUs not spent. False (nothing changed) by default: Hard buys as always.
   */
  default boolean reviewPurchase(
      final ProData proData,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final ProPurchaseOptionMap purchaseOptions,
      final int remainingPus) {
    return false;
  }

  /**
   * Whether the purchase may buy sea transports (Pro+, step R3a: not while an idle empty usable
   * transport exists, for the USA and the United Kingdom of the strategist with the commitment on).
   * Always by default: Hard and Hard Beta buy as always.
   */
  default boolean buysSeaTransports(final ProData proData) {
    return true;
  }

  /**
   * Units the combat move never loads on a transport for an amphibious assault (Pro+, step R3a: the
   * landing force held in preparation). None by default.
   */
  default Set<Unit> amphibiousHeldUnits(final ProData proData) {
    return Set.of();
  }

  /**
   * Called by the combat move after Hard chose its attacks and units, before the moves are made
   * (Pro+, step R2c: a forced attack is checked again with the units really sent, and completed
   * with units not committed to other battles or given up). Nothing by default.
   *
   * @param attackMap Hard's attacks (territory → units, amphibious and bombarding units)
   */
  default void reviewAttacks(
      final ProData proData,
      final ProOddsCalculator calc,
      final Map<Territory, ProTerritory> attackMap) {}

  /**
   * Strategic value the purchase gives the place territory {@code t} (Pro+ step P4: a neutral
   * nation's sea zone valued by the coasts of its future enemies). Hard's {@code value} by default.
   */
  default double placeTerritoryValue(final ProData proData, final Territory t, final double value) {
    return value;
  }

  /**
   * Damage points of {@code factory} the purchase repairs, {@code damage} being its whole damage
   * and {@code pusRemaining} the PUs not spent yet (Pro+ step P4: only what the turn's placement
   * needs). The whole damage by default.
   */
  default int repairDamage(
      final ProData proData, final Unit factory, final int damage, final int pusRemaining) {
    return damage;
  }

  /**
   * Whether the combat move keeps the attack on {@code patd} although the defensive stance would
   * drop it (Pro+ step P4: a favorable counterattack at home while the capital holds). Never by
   * default.
   */
  default boolean keepsAttackInDefensiveStance(final ProData proData, final ProTerritory patd) {
    return false;
  }

  /**
   * Points the non-combat move adds to the defense priority of {@code t} (Pro+ step P4: own
   * factories at the front). 0 by default.
   */
  default double defensePriorityBonus(final ProData proData, final Territory t) {
    return 0;
  }

  /**
   * Range of {@code unit} (in {@code from}) when {@code player} plans its own attacks (Pro+ step
   * P14: with the bonus of an operational air base the engine gives at the start of the combat
   * move). Hard's range ({@code hardRange}: the movement left) by default.
   */
  default java.math.BigDecimal ownAttackAirRange(
      final ProData proData,
      final GamePlayer player,
      final Unit unit,
      final Territory from,
      final java.math.BigDecimal hardRange) {
    return hardRange;
  }

  /**
   * Sea zones where the air units of {@code player} may land on a carrier after its own attacks
   * (Pro+ step P14). None by default: Hard counts no carrier for its own attacks.
   */
  default Set<Territory> ownAttackCarrierLandings(final ProData proData, final GamePlayer player) {
    return Set.of();
  }

  /**
   * Called when {@link #ownAttackAirRange} or {@link #ownAttackCarrierLandings} let {@code unit}
   * attack {@code target}, which Hard's range and landings would not ({@code carrier}: only with a
   * carrier landing). Nothing by default.
   */
  default void ownAttackAirOptionAdded(
      final ProData proData,
      final Unit unit,
      final Territory from,
      final Territory target,
      final boolean carrier) {}

  /**
   * Pro+ (fix "non combattenti soli"): the non-combat move never uses an own land unit that cannot
   * fight land units (defense 0, e.g. the AA guns) as the one defender of a border territory, and
   * at the end moves such units out of a territory an enemy land attack can reach where no unit
   * able to fight stays with them ({@link ProNonCombatantGuard}). Never by default: Hard leaves
   * them there.
   */
  default boolean protectsNonCombatants(final ProData proData) {
    return false;
  }
}
