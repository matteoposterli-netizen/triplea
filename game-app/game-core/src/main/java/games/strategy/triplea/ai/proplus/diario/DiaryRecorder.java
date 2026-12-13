package games.strategy.triplea.ai.proplus.diario;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import games.strategy.engine.data.BattleRecordsList;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.Properties;
import games.strategy.triplea.ai.pro.AbstractProAi;
import games.strategy.triplea.ai.pro.ProAttackWorth;
import games.strategy.triplea.ai.pro.ProCapitalGuard;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.ProDecisionRecorder;
import games.strategy.triplea.ai.pro.ProPurchaseOrders;
import games.strategy.triplea.ai.pro.ProStagingOrders;
import games.strategy.triplea.ai.pro.ProThreat;
import games.strategy.triplea.ai.pro.ProTuning;
import games.strategy.triplea.ai.pro.ProWarDecision;
import games.strategy.triplea.ai.pro.data.ProBattleResult;
import games.strategy.triplea.ai.pro.data.ProPlaceTerritory;
import games.strategy.triplea.ai.pro.data.ProPurchaseTerritory;
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProMatches;
import games.strategy.triplea.ai.pro.util.ProTerritoryValueUtils;
import games.strategy.triplea.ai.pro.util.ProUtils;
import games.strategy.triplea.ai.proplus.Ablazione;
import games.strategy.triplea.ai.proplus.OperazioniAnfibie;
import games.strategy.triplea.ai.proplus.ProPlusSettings;
import games.strategy.triplea.ai.proplus.ProPlusTuning;
import games.strategy.triplea.ai.proplus.RiskLevel;
import games.strategy.triplea.ai.proplus.StrumentiRitardo;
import games.strategy.triplea.ai.proplus.TestaDiPonte;
import games.strategy.triplea.ai.proplus.strategia.OrdiniTurno;
import games.strategy.triplea.ai.proplus.strategia.PianoAttivo;
import games.strategy.triplea.ai.proplus.strategia.Strategia;
import games.strategy.triplea.ai.proplus.strategia.Valutazione;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.battle.BattleTracker;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.data.BattleRecords;
import games.strategy.triplea.util.TuvCostsCalculator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import org.triplea.java.collections.IntegerMap;

/**
 * The Pro+ decision diary of one AI player ("Pro+ (AI)", "Hard (AI)", "Hard Beta (AI)").
 *
 * <p>It only observes: it copies names and numbers out of what the Pro AI hands it, reads the
 * board, and writes {@link GameDiary} files. It never changes AI data, never runs a battle
 * simulation and catches every error of its own (after the first one it stays silent for the rest
 * of the game), so it can't change or stop the game.
 *
 * <p>A turn: purchase (the AI plans its attacks in a simulation, then buys) -> combat move (the
 * plan is executed) -> battles -> non-combat move (real outcome of each battle) -> place.
 */
public final class DiaryRecorder implements ProDecisionRecorder {
  private static final int TOP_SHOWN = 5;
  private static final int TOP_COMPARED = 10;
  private static final String UNITS_NOT_WORTH = "units_not_worth";

  private final AbstractProAi ai;
  private boolean broken;
  private boolean active;
  private @Nullable GameDiary diary;
  private int round = -1;
  private String playerName = "";
  private String phase = "";
  private boolean turnOpen;
  private long diaryNanos;
  private final Map<String, Long> phaseMillis = new LinkedHashMap<>();

  /** Closes this recorder's open turn; handed to the diary (see {@link GameDiary#turnStarted}). */
  private Runnable turnCloser = () -> {};

  // purchase
  private final Map<String, Integer> boughtSoFar = new TreeMap<>();
  private final List<String[]> purchaseSteps = new ArrayList<>();
  private Map<String, Integer> purchaseTotal = Map.of();
  private boolean purchaseWritten = true;
  private int pusAtStart;
  private int purchaseSpent;
  private int repairSpent;
  private int pusLeft;

  /** Amphibious operations of the turn (text, JSON), written when the non-combat move starts. */
  private @Nullable String pendingOperationsText;

  private final List<JsonObject> pendingOperationsJson = new ArrayList<>();
  private @Nullable ProPurchaseOrders planOrders;
  private @Nullable ProPurchaseOrders.Result planResult;
  private @Nullable ProPurchaseOrders.DefenseShare defenseShare;
  private List<ProThreat> threatDefended = List.of();
  private int threatPusSaved = -1;
  private int threatTerritoriesSaved;

  /** Politics lines of the coming turn (politics comes before the turn opens), by player. */
  private final List<String[]> pendingPolitics = new ArrayList<>();

  private Map<String, Double> unitCosts = Map.of();

  // combat plan
  private boolean planFrozen;
  private boolean ignorePlan;
  private boolean attacksWritten = true;
  private Map<String, AttackRecord> attacks = new LinkedHashMap<>();
  private Set<String> alive = new LinkedHashSet<>();
  private List<String> neutralsNotConsidered = List.of();
  private final List<AttackRecord> raids = new ArrayList<>();
  private final List<AttackRecord> pendingOutcomes = new ArrayList<>();

  private DiaryRecorder(final AbstractProAi ai) {
    this.ai = ai;
  }

  /** Gives {@code ai} a decision diary (written only while the diary is on). */
  public static void attach(final AbstractProAi ai) {
    ai.getProData().setRecorder(new DiaryRecorder(ai));
  }

  /** {@link #attach} that returns {@code ai}, for the player type factories. */
  public static <T extends AbstractProAi> T attachedTo(final T ai) {
    attach(ai);
    return ai;
  }

  // ---------------------------------------------------------------- phases (real game only)

  @Override
  public void phaseStart(final GameState data, final GamePlayer player, final String phase) {
    guard(
        () -> {
          this.phase = phase;
          if ("bid".equals(phase)) {
            return;
          }
          final int newRound = data.getSequence().getRound();
          if (!turnOpen || newRound != round || !player.getName().equals(playerName)) {
            closeTurn(data);
            openTurn(data, player, newRound);
          }
          if (!active) {
            return;
          }
          if ("combat".equals(phase)) {
            writePurchases();
          } else if ("noncombat".equals(phase) || "place".equals(phase)) {
            writePurchases();
            resolveOutcomes(data);
            writeOperations();
          }
        });
  }

  @Override
  public void phaseEnd(
      final GameState data, final GamePlayer player, final String phase, final long millis) {
    guard(
        () -> {
          if (!active || "bid".equals(phase)) {
            return;
          }
          phaseMillis.merge(phase, millis, Long::sum);
          switch (phase) {
            case "purchase" -> writePurchases();
            case "combat" -> {
              checkExecuted(data);
              writeAttacks(data);
            }
            case "place" -> closeTurn(data);
            default -> {
              // nothing else to write
            }
          }
        });
  }

  private void openTurn(final GameState data, final GamePlayer player, final int newRound) {
    round = newRound;
    playerName = player.getName();
    turnOpen = true;
    diary =
        DiarySettings.isEnabled() && data instanceof GameData gameData
            ? GameDiary.forGame(gameData).orElse(null)
            : null;
    active = diary != null;
    phaseMillis.clear();
    diaryNanos = 0;
    boughtSoFar.clear();
    purchaseSteps.clear();
    purchaseTotal = Map.of();
    purchaseSpent = 0;
    repairSpent = 0;
    pusLeft = 0;
    pendingOperationsText = null;
    pendingOperationsJson.clear();
    purchaseWritten = false;
    planOrders = null;
    planResult = null;
    defenseShare = null;
    threatDefended = List.of();
    threatPusSaved = -1;
    threatTerritoriesSaved = 0;
    planFrozen = false;
    attacksWritten = false;
    attacks = new LinkedHashMap<>();
    alive = new LinkedHashSet<>();
    raids.clear();
    neutralsNotConsidered = List.of();
    if (!active) {
      return;
    }
    final GameState turnData = data;
    turnCloser = () -> guard(() -> closeTurn(turnData));
    diary.turnStarted(turnCloser);
    pusAtStart = player.isNull() ? 0 : player.getResources().getQuantity("PUs");
    final boolean lowLuck = Properties.getLowLuck(data.getProperties());
    final String alliance = ProPlusSettings.allianceOf(data, player).orElse("-");
    final double desired;
    final double minimum;
    final String risk;
    final JsonObject json = event("inizio_turno");
    String planText = "";
    if (ProPlusTuning.unwrap(ai.getProData().getTuning()) instanceof ProPlusTuning tuning) {
      final Optional<PianoAttivo> plan = tuning.plan(data, player);
      // step ABLAZIONE: the components turned off for the alliance
      final Set<Ablazione.Componente> off =
          ProPlusSettings.allianceOf(data, player)
              .map(a -> Ablazione.spenti(data.getProperties(), a))
              .orElse(java.util.Set.of());
      final String offText =
          off.isEmpty()
              ? ""
              : String.format(
                  "  Ablazione: componenti Pro+ spenti: %s%n",
                  off.size() == Ablazione.Componente.values().length
                      ? "tutti (Pro+ nudo)"
                      : String.join(
                          ", ", off.stream().map(Ablazione.Componente::id).sorted().toList()));
      planText =
          offText
              + plan.map(p -> planText(p, lowLuck))
                  .orElse(
                      off.contains(Ablazione.Componente.PIANO)
                          ? String.format("  Stato maggiore: spento (ablazione)%n")
                          : String.format(
                              "  Stato maggiore: nessun piano (nessun file di strategia per"
                                  + " questa mappa)%n"));
      plan.ifPresent(p -> json.add("piano", planJson(p, lowLuck)));
      if (!off.isEmpty()) {
        final JsonArray offJson = new JsonArray();
        off.stream().map(Ablazione.Componente::id).sorted().forEach(offJson::add);
        json.add("ablazione", offJson);
      }
      final RiskLevel level = ProPlusSettings.riskLevelFor(data, player);
      if (off.contains(Ablazione.Componente.SOGLIE_RISCHIO)) {
        desired = games.strategy.triplea.ai.pro.ProTuning.DEFAULT.winPercentage(lowLuck);
        minimum = games.strategy.triplea.ai.pro.ProTuning.DEFAULT.minWinPercentage(lowLuck);
        risk = "soglie di Hard (ablazione)";
      } else {
        desired = level.desiredWinPercentage(lowLuck);
        minimum = level.minimumWinPercentage(lowLuck);
        risk = "rischio " + level.getLabel();
      }
      json.addProperty("rischio_livello", level.getLevel());
      json.addProperty("rischio", level.getLabel());
    } else {
      desired = ProTuning.DEFAULT.winPercentage(lowLuck);
      minimum = ProTuning.DEFAULT.minWinPercentage(lowLuck);
      risk = ai.getProData().isBeta() ? "Hard Beta" : "Hard";
    }
    json.addProperty("alleanza", alliance);
    json.addProperty("soglia_desiderata", desired);
    json.addProperty("soglia_minima", minimum);
    json.addProperty("low_luck", lowLuck);
    json.addProperty("pu", pusAtStart);
    diary.json(json);
    diary.text(
        String.format(
            Locale.ROOT,
            "%n================================================================%n"
                + "Round %d - %s (%s, %s, %s: soglie %s/%s%s) - %d PU%n",
            round,
            Italian.nation(playerName),
            Italian.alliance(alliance),
            ai.getPlayerLabel(),
            risk,
            Italian.number(desired),
            Italian.number(minimum),
            lowLuck ? ", Low Luck" : "",
            pusAtStart));
    if (!planText.isEmpty()) {
      diary.text(planText);
    }
  }

  /**
   * Eg: "Stato maggiore Asse: piano A Barbarossa (fissato al round 1), fase R1-2", the fronts with
   * modifier and effective risk, the nation's objectives and role.
   */
  private String planText(final PianoAttivo plan, final boolean lowLuck) {
    final StringBuilder sb = new StringBuilder();
    sb.append("  Stato maggiore ")
        .append(Italian.alliance(plan.getAlleanza()))
        .append(": piano ")
        .append(plan.getPiano().label());
    if (plan.getRoundSubentro().isPresent()) {
      sb.append(" (subentrato al round ").append(plan.getRoundSubentro().get()).append(')');
    } else {
      plan.getRoundInizio()
          .ifPresentOrElse(
              r -> sb.append(" (fissato al round ").append(r).append(')'),
              () -> sb.append(" (non ancora fissato)"));
    }
    final Strategia.Fase fase = plan.getFase();
    sb.append(", fase ").append(fase == null ? "nessuna (tutti i fronti 0)" : fase.label());
    // step 3d-1: the posture of the round
    sb.append(", postura ").append(plan.getPostura());
    sb.append(String.format("%n  Fronti -> rischio effettivo (soglie desiderata/minima):"));
    plan.livelliPerFronte()
        .forEach(
            (front, level) ->
                sb.append(' ')
                    .append(front)
                    .append(' ')
                    .append(plan.modificatore(front) == 0 ? "0" : signed(plan.modificatore(front)))
                    .append(" = ")
                    .append(level.getLabel())
                    .append(' ')
                    .append(Italian.number(level.desiredWinPercentage(lowLuck)))
                    .append('/')
                    .append(Italian.number(level.minimumWinPercentage(lowLuck)))
                    .append(';'));
    sb.setLength(sb.length() - 1);
    sb.append(String.format("%n  Obiettivi del piano per %s: ", Italian.nation(playerName)));
    sb.append(
        plan.getObiettivi().isEmpty()
            ? "nessuno"
            : String.join(
                ", ",
                plan.getObiettivi().stream()
                    .map(o -> o.label() + " (peso " + Italian.number(o.peso()) + ")")
                    .toList()));
    final String role = plan.getPiano().ruoli().get(playerName);
    if (role != null) {
      sb.append(String.format("%n  Ruolo: %s", role));
    }
    return sb.append(String.format("%n")).toString();
  }

  private static JsonObject planJson(final PianoAttivo plan, final boolean lowLuck) {
    final JsonObject json = new JsonObject();
    json.addProperty("alleanza", plan.getAlleanza());
    json.addProperty("id", plan.getPiano().id());
    json.addProperty("nome", plan.getPiano().nome());
    plan.getRoundInizio().ifPresent(r -> json.addProperty("round_inizio", r));
    json.addProperty("fase", plan.getFase() == null ? null : plan.getFase().label());
    final JsonObject fronts = new JsonObject();
    plan.livelliPerFronte()
        .forEach(
            (front, level) -> {
              final JsonObject f = new JsonObject();
              f.addProperty("modificatore", plan.modificatore(front));
              f.addProperty("rischio_livello", level.getLevel());
              f.addProperty("rischio", level.getLabel());
              f.addProperty("soglia_desiderata", level.desiredWinPercentage(lowLuck));
              f.addProperty("soglia_minima", level.minimumWinPercentage(lowLuck));
              fronts.add(front, f);
            });
    json.add("fronti", fronts);
    final JsonArray objectives = new JsonArray();
    plan.getObiettivi()
        .forEach(
            o -> {
              final JsonObject j = new JsonObject();
              j.addProperty("obiettivo", o.label());
              j.addProperty("peso", o.peso());
              objectives.add(j);
            });
    json.add("obiettivi", objectives);
    return json;
  }

  private void closeTurn(final GameState data) {
    if (!turnOpen) {
      return;
    }
    turnOpen = false;
    if (!active || diary == null) {
      return;
    }
    diary.turnEnded(turnCloser);
    writePurchases();
    if (!attacksWritten && !attacks.isEmpty()) {
      writeAttacks(data);
    }
    resolveOutcomes(data);
    final StringBuilder sb = new StringBuilder("  Tempo AI:");
    final JsonObject json = event("fine_turno");
    phaseMillis.forEach(
        (p, ms) -> {
          sb.append(String.format(Locale.ROOT, " %s %.1f s,", phaseName(p), ms / 1000.0));
          json.addProperty("ms_" + p, ms);
        });
    final double diaryMs = diaryNanos / 1_000_000.0;
    sb.append(String.format(Locale.ROOT, " di cui diario %.0f ms%n", diaryMs));
    json.addProperty("ms_diario", Math.round(diaryMs));
    diary.json(json);
    diary.text(sb.toString());
  }

  private static String phaseName(final String phase) {
    return switch (phase) {
      case "purchase" -> "acquisti (con piano d'attacco)";
      case "combat" -> "combattimento";
      case "noncombat" -> "movimento";
      case "place" -> "piazzamento";
      default -> phase;
    };
  }

  // ---------------------------------------------------------------- purchase

  @Override
  public void purchaseStep(
      final ProData proData,
      final String step,
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final Map<Territory, ProPurchaseTerritory> factoryTerritories) {
    guard(
        () -> {
          if (!active || !"purchase".equals(phase)) {
            return;
          }
          final Map<String, Integer> now = boughtUnits(purchaseTerritories, factoryTerritories);
          final Map<String, Integer> delta = new TreeMap<>();
          for (final String type : union(now.keySet(), boughtSoFar.keySet())) {
            final int d = now.getOrDefault(type, 0) - boughtSoFar.getOrDefault(type, 0);
            if (d != 0) {
              delta.put(type, d);
            }
          }
          boughtSoFar.clear();
          boughtSoFar.putAll(now);
          if ("done".equals(step) || "error".equals(step)) {
            purchaseTotal = new TreeMap<>(now);
            purchaseSpent = cost(proData, now);
            // the purchase is made: what is not spent on units went to repairs or is left
            pusLeft = proData.getPlayer().getResources().getQuantity("PUs");
            repairSpent = Math.max(0, pusAtStart - purchaseSpent - pusLeft);
            final JsonObject json = event("acquisti_totale");
            json.add("unita", counts(now));
            json.addProperty("pu_spesi", purchaseSpent);
            json.addProperty("pu_disponibili", pusAtStart);
            json.addProperty("pu_riparazioni", repairSpent);
            json.addProperty("pu_avanzati", pusLeft);
            json.addProperty("esito", step);
            diary.json(json);
            if ("error".equals(step)) {
              purchaseSteps.add(new String[] {step, ""});
            }
            return;
          }
          if (delta.isEmpty()) {
            return;
          }
          purchaseSteps.add(new String[] {step, Italian.unitChanges(delta)});
          final JsonObject json = event("acquisto");
          json.addProperty("passo", step);
          json.addProperty("motivo", Italian.purchaseStep(step));
          json.add("unita", counts(delta));
          diary.json(json);
        });
  }

  private static Map<String, Integer> boughtUnits(
      final Map<Territory, ProPurchaseTerritory> purchaseTerritories,
      final Map<Territory, ProPurchaseTerritory> factoryTerritories) {
    final Set<ProPlaceTerritory> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    final Set<Unit> units = Collections.newSetFromMap(new IdentityHashMap<>());
    for (final Map<Territory, ProPurchaseTerritory> map :
        List.of(purchaseTerritories, factoryTerritories)) {
      for (final ProPurchaseTerritory ppt : map.values()) {
        for (final ProPlaceTerritory place : ppt.getCanPlaceTerritories()) {
          if (seen.add(place)) {
            units.addAll(place.getPlaceUnits());
          }
        }
      }
    }
    return countTypes(units);
  }

  private static int cost(final ProData proData, final Map<String, Integer> units) {
    if (proData.getPurchaseOptions() == null) {
      return 0;
    }
    final Map<String, Double> unitCost = new HashMap<>();
    proData
        .getPurchaseOptions()
        .getAllOptions()
        .forEach(
            o ->
                unitCost.putIfAbsent(
                    o.getUnitType().getName(),
                    o.getCost() / (double) Math.max(1, o.getQuantity())));
    return (int)
        Math.round(
            units.entrySet().stream()
                .mapToDouble(e -> unitCost.getOrDefault(e.getKey(), 0.0) * e.getValue())
                .sum());
  }

  private void writePurchases() {
    if (purchaseWritten || diary == null) {
      return;
    }
    purchaseWritten = true;
    final StringBuilder sb = new StringBuilder();
    if (purchaseSteps.isEmpty() && purchaseTotal.isEmpty()) {
      sb.append("  Acquisti: nessuno\n");
    } else {
      sb.append("  Acquisti: ").append(Italian.units(purchaseTotal));
      sb.append(" (spesi ").append(purchaseSpent).append(" di ").append(pusAtStart).append(" PU");
      if (repairSpent > 0) {
        sb.append(", riparazioni fabbriche ").append(repairSpent).append(" PU");
      }
      if (pusLeft > 0) {
        sb.append(", avanzati ").append(pusLeft).append(" PU");
      }
      sb.append(")\n");
      for (final String[] step : purchaseSteps) {
        sb.append("    - ").append(Italian.purchaseStep(step[0]));
        if (!step[1].isEmpty()) {
          sb.append(": ").append(step[1]);
        }
        sb.append('\n');
      }
    }
    for (final String[] p : pendingPolitics) {
      if (p[0].equals(playerName) && p[1].equals(String.valueOf(round))) {
        sb.insert(0, "  Politica: " + p[2] + "\n");
        final JsonObject json = event("politica");
        json.addProperty("nemico", p[3]);
        json.addProperty("decisione", p[4]);
        json.addProperty("motivo", p[2]);
        diary.json(json);
      }
    }
    pendingPolitics.clear();
    if (defenseShare != null) {
      sb.append(defenseShareText(defenseShare));
    }
    if (threatPusSaved >= 0) {
      for (final ProThreat t : threatDefended) {
        sb.append("  difendo ").append(t.territory()).append(": ").append(threatText(t));
        sb.append('\n');
      }
      sb.append("  PU risparmiati sulla difesa: ").append(threatPusSaved);
      if (threatTerritoriesSaved > 0) {
        sb.append(" (stima: difesa di Hard per ")
            .append(threatTerritoriesSaved)
            .append(
                threatTerritoriesSaved == 1 ? " territorio minacciato" : " territori minacciati")
            .append(" solo da nazioni che non possono attaccare prima del prossimo turno)");
      }
      sb.append('\n');
    }
    if (planOrders != null && planResult != null) {
      sb.append(planPurchaseText(planOrders, planResult));
    }
    diary.text(sb.toString());
  }

  @Override
  public void strategyBudget(
      final ProData proData, final games.strategy.triplea.ai.pro.ProStrategyBudget budget) {
    // step C2-bis: the real split of the strategist's purchase, read after the purchase (diary
    // on/off; the purchase runs on a copy of the game, so the record is written on the real one)
    guard(
        () ->
            games.strategy.triplea.ai.proplus.Difesa.budgetAcquisto(
                proData.getPlayer().getName(), proData.getData().getSequence().getRound(), budget));
  }

  @Override
  public void purchaseDefenseShare(
      final ProData proData,
      final ProPurchaseOrders orders,
      final ProPurchaseOrders.DefenseShare share) {
    guard(
        () -> {
          // step COERENZA STIME: the strategist's count of the defenses cut by the operations'
          // share of the PUs (threatened land left with no more than the allowance), diary on/off
          if (!share.limited().isEmpty()
              && share.spentCritical() + share.spentLimited() + 3 > share.defenseCap()
              && games.strategy.triplea.ai.proplus.Stratega.gioca(
                  proData.getData(), proData.getPlayer())) {
            games.strategy.triplea.ai.proplus.ProPlusSettings.allianceOf(
                    proData.getData(), proData.getPlayer())
                .ifPresent(
                    a ->
                        games.strategy.triplea.ai.proplus.Stratega.contaBlocco(
                            proData.getData().getProperties(),
                            a,
                            "quota_pu",
                            String.format(
                                Locale.ROOT,
                                "R%d %s: difesa di %s limitata a %d PU (quota operazioni %.0f%%)",
                                proData.getData().getSequence().getRound(),
                                proData.getPlayer().getName(),
                                String.join(", ", share.limited().keySet()),
                                share.defenseCap(),
                                share.minimumShare())));
          }
          if (!active || !"purchase".equals(phase)) {
            return;
          }
          defenseShare = share;
          final JsonObject json = event("quota_piano");
          json.addProperty("ordini", orders.label());
          json.addProperty("pu", share.pus());
          json.addProperty("quota_minima_piano", share.minimumShare());
          json.addProperty("tetto_difesa", share.defenseCap());
          json.addProperty("soglia_rischio", share.threshold());
          final JsonObject critical = new JsonObject();
          share.critical().forEach((t, r) -> critical.addProperty(t, round1(r)));
          json.add("difesa_a_rischio", critical);
          json.addProperty("pu_difesa_a_rischio", share.spentCritical());
          final JsonObject limited = new JsonObject();
          share.limited().forEach((t, r) -> limited.addProperty(t, round1(r)));
          json.add("difesa_nel_tetto", limited);
          json.addProperty("pu_difesa_nel_tetto", share.spentLimited());
          json.addProperty("pu_al_piano", share.pusLeft());
          diary.json(json);
        });
  }

  /**
   * Eg: "Quota del piano: almeno 70% di 35 PU al piano (difesa urgente fino a 10 PU): difesa 8 PU,
   * al piano 27 PU (77%)" and why the defense took what it took.
   */
  private static String defenseShareText(final ProPurchaseOrders.DefenseShare share) {
    final StringBuilder sb = new StringBuilder();
    final int defense = share.spentCritical() + share.spentLimited();
    sb.append(
        String.format(
            Locale.ROOT,
            "  Quota del piano: almeno %s di %d PU al piano (difesa urgente fino a %d PU):"
                + " difesa %d PU, al piano %d PU (%s)%n",
            Italian.percent(share.minimumShare()),
            share.pus(),
            share.defenseCap(),
            defense,
            share.pusLeft(),
            Italian.percent(100.0 * share.pusLeft() / Math.max(1, share.pus()))));
    if (!share.critical().isEmpty()) {
      sb.append(
          String.format(
              "    difesa senza tetto %d PU: fabbrica/capitale a rischio di essere presa (win%%"
                  + " nemica oltre %s): %s%n",
              share.spentCritical(),
              Italian.percent(share.threshold()),
              riskList(share.critical())));
    }
    if (!share.limited().isEmpty()) {
      sb.append(
          String.format(
              "    difesa nel tetto %d PU: territori minacciati ma non a rischio di caduta: %s%n",
              share.spentLimited(), riskList(share.limited())));
    }
    if (share.critical().isEmpty() && share.limited().isEmpty()) {
      sb.append("    nessun territorio minacciato: tutti i PU al piano\n");
    }
    return sb.toString();
  }

  /** Eg: "Eastern United States 18%, Germany 34%". */
  private static String riskList(final Map<String, Double> risks) {
    return risks.entrySet().stream()
        .map(e -> e.getKey() + " " + Italian.percent(e.getValue()))
        .collect(Collectors.joining(", "));
  }

  @Override
  public void purchaseOrders(
      final ProData proData,
      final ProPurchaseOrders orders,
      final ProPurchaseOrders.Result result) {
    guard(
        () -> {
          if (!active || !"purchase".equals(phase)) {
            return;
          }
          planOrders = orders;
          planResult = result;
          unitCosts = unitCosts(proData);
          final JsonObject json = event("acquisti_piano");
          json.addProperty("ordini", orders.label());
          json.addProperty("pu_dopo_difesa", result.budget());
          json.addProperty("pu_avanzati", result.left());
          final JsonObject mix = new JsonObject();
          for (final ProPurchaseOrders.Category c : orders.mix()) {
            final JsonObject j = new JsonObject();
            j.addProperty("percento", c.percent());
            j.addProperty("pu_obiettivo", round1(result.targets().get(c.name())));
            j.addProperty("pu_piano", result.spent().getOrDefault(c.name(), 0));
            j.add("unita_piano", counts(result.units().getOrDefault(c.name(), Map.of())));
            mix.add(c.name(), j);
          }
          json.add("mix", mix);
          final JsonObject placed = new JsonObject();
          result.placements().forEach((t, units) -> placed.add(t, counts(units)));
          json.add("piazzamento", placed);
          final JsonArray missing = new JsonArray();
          result.mandatoryMissing().forEach(missing::add);
          json.add("obbligati_mancanti", missing);
          final JsonObject exposed = new JsonObject();
          result.exposed().forEach((zone, tuv) -> exposed.addProperty(zone, round1(tuv)));
          json.add("zone_esposte", exposed);
          diary.json(json);
        });
  }

  /**
   * Eg: "Mix del piano (A Barbarossa, Germans R1-3), 30 PU dopo la difesa urgente:" then per
   * category the target, what the plan's purchase bought and what the whole turn bought.
   */
  private String planPurchaseText(
      final ProPurchaseOrders orders, final ProPurchaseOrders.Result result) {
    final StringBuilder sb = new StringBuilder();
    sb.append(
        String.format(
            "  Mix del piano (%s), %d PU dopo la difesa urgente (%d avanzati al resto"
                + " dell'acquisto):%n",
            orders.label(), result.budget(), result.left()));
    final Map<String, Integer> realSpent = realSpentByCategory(orders);
    final int total = Math.max(1, purchaseSpent);
    for (final ProPurchaseOrders.Category c : orders.mix()) {
      final Map<String, Integer> units = result.units().getOrDefault(c.name(), Map.of());
      sb.append(
          String.format(
              Locale.ROOT,
              "    - %s: obiettivo %s%% = %s PU; piano %d PU (%s); reale nel turno %d PU (%s)%n",
              c.name(),
              Italian.number(c.percent()),
              Italian.number(result.targets().get(c.name())),
              result.spent().getOrDefault(c.name(), 0),
              Italian.units(units),
              realSpent.getOrDefault(c.name(), 0),
              Italian.percent(100.0 * realSpent.getOrDefault(c.name(), 0) / total)));
    }
    for (final ProPurchaseOrders.Mandatory m : orders.mandatory()) {
      if (orders.mix().stream().anyMatch(c -> c.name().equals(m.category()))) {
        continue;
      }
      sb.append(
          String.format(
              Locale.ROOT,
              "    - %s (obbligato, almeno %d): piano %d PU (%s); reale nel turno %d PU (%s)%n",
              m.category(),
              m.minimum(),
              result.spent().getOrDefault(m.category(), 0),
              Italian.units(result.units().getOrDefault(m.category(), Map.of())),
              realSpent.getOrDefault(m.category(), 0),
              Italian.percent(100.0 * realSpent.getOrDefault(m.category(), 0) / total)));
    }
    final int other = realSpent.getOrDefault("", 0);
    if (other > 0) {
      sb.append(
          String.format(
              "    - fuori dal mix (difesa urgente, avanzi, altre unita'): %d PU (%s)%n",
              other, Italian.percent(100.0 * other / total)));
    }
    result
        .exposed()
        .forEach(
            (zone, tuv) ->
                sb.append(
                    String.format(
                        "    ! navi del piano in una zona attaccabile (nessuna zona sicura): %s,"
                            + " il nemico puo' attaccare con %s TUV oltre la difesa%n",
                        zone, Italian.number(tuv))));
    for (final String missing : result.mandatoryMissing()) {
      sb.append("    ! acquisto obbligato non fatto: ").append(missing).append('\n');
    }
    if (!result.placements().isEmpty()) {
      sb.append("    Piazzamento del piano: ");
      sb.append(
          result.placements().entrySet().stream()
              .map(e -> e.getKey() + " " + Italian.units(e.getValue()))
              .collect(Collectors.joining("; ")));
      sb.append('\n');
    }
    return sb.toString();
  }

  /**
   * PUs of the whole turn's purchase per category of the mix: a unit type counts in the first
   * category that has it (mix order, then mandatory categories); "" = in none.
   */
  private Map<String, Integer> realSpentByCategory(final ProPurchaseOrders orders) {
    final Map<String, String> categoryOf = new HashMap<>();
    orders.mix().forEach(c -> c.unitTypes().forEach(u -> categoryOf.putIfAbsent(u, c.name())));
    orders
        .mandatory()
        .forEach(m -> m.unitTypes().forEach(u -> categoryOf.putIfAbsent(u, m.category())));
    final Map<String, Double> spent = new HashMap<>();
    purchaseTotal.forEach(
        (type, count) ->
            spent.merge(
                categoryOf.getOrDefault(type, ""),
                unitCosts.getOrDefault(type, 0.0) * count,
                Double::sum));
    final Map<String, Integer> rounded = new HashMap<>();
    spent.forEach((k, v) -> rounded.put(k, (int) Math.round(v)));
    return rounded;
  }

  private static Map<String, Double> unitCosts(final ProData proData) {
    final Map<String, Double> unitCost = new HashMap<>();
    if (proData.getPurchaseOptions() != null) {
      proData
          .getPurchaseOptions()
          .getAllOptions()
          .forEach(
              o ->
                  unitCost.putIfAbsent(
                      o.getUnitType().getName(),
                      o.getCost() / (double) Math.max(1, o.getQuantity())));
    }
    return unitCost;
  }

  // ---------------------------------------------------------------- staging (non-combat move)

  @Override
  public void staging(
      final ProData proData,
      final ProStagingOrders orders,
      final ProStagingOrders.Result result,
      final Map<Territory, ProTerritory> moveMap) {
    guard(
        () -> {
          if (!active || !"noncombat".equals(phase)) {
            return;
          }
          final GamePlayer player = proData.getPlayer();
          final Map<String, Integer> movedTo = new TreeMap<>();
          final Map<String, Integer> stayed = new TreeMap<>();
          int closer = 0;
          int same = 0;
          int farther = 0;
          double distanceBefore = 0;
          double distanceAfter = 0;
          int measured = 0;
          for (final ProTerritory dest : moveMap.values()) {
            for (final Unit u : dest.getUnits()) {
              if (!u.isOwnedBy(player) || Matches.unitIsInfrastructure().test(u)) {
                continue;
              }
              final Territory from = proData.getUnitTerritory(u);
              final Territory to = dest.getTerritory();
              if (from == null || from.equals(to)) {
                stayed.merge(to.getName(), 1, Integer::sum);
                continue;
              }
              movedTo.merge(to.getName(), 1, Integer::sum);
              final int before = result.distance().getOrDefault(from, ProStagingOrders.RANGE + 1);
              final int after = result.distance().getOrDefault(to, ProStagingOrders.RANGE + 1);
              if (after < before) {
                closer++;
              } else if (after == before) {
                same++;
              } else {
                farther++;
              }
              distanceBefore += before;
              distanceAfter += after;
              measured++;
            }
          }
          final StringBuilder sb = new StringBuilder();
          sb.append(
              String.format(
                  "  Ammassamento (%s)%s, raccolta: %s%n",
                  orders.label(),
                  orders.front().isEmpty() ? "" : " verso il fronte " + orders.front(),
                  String.join(", ", orders.territories())));
          final int moved = closer + same + farther;
          sb.append(
              String.format(
                  Locale.ROOT,
                  "    unita' mosse %d: %d avvicinate alla raccolta, %d alla stessa distanza, %d"
                      + " allontanate; distanza media %s -> %s (oltre %d = %d)%n",
                  moved,
                  closer,
                  same,
                  farther,
                  Italian.number(measured == 0 ? 0 : distanceBefore / measured),
                  Italian.number(measured == 0 ? 0 : distanceAfter / measured),
                  ProStagingOrders.RANGE,
                  ProStagingOrders.RANGE + 1));
          if (!movedTo.isEmpty()) {
            sb.append("    destinazioni: ")
                .append(stagingPlaces(movedTo, proData, result))
                .append('\n');
          }
          if (!stayed.isEmpty()) {
            sb.append("    ferme: ").append(stagingPlaces(stayed, proData, result)).append('\n');
          }
          sb.append(
              String.format(
                  Locale.ROOT,
                  "    Perche': dopo i movimenti di difesa dei territori minacciati, ogni"
                      + " destinazione riceve un bonus di valore = forza %s x %s (terra) / %s"
                      + " (mare) / (1 + distanza dalla raccolta); le riserve vanno dove il valore"
                      + " totale e' piu' alto.%n",
                  Italian.number(orders.strength()),
                  Italian.number(result.landScale()),
                  Italian.number(result.seaScale())));
          diary.text(sb.toString());
          final JsonObject json = event("ammassamento");
          json.addProperty("ordini", orders.label());
          json.addProperty("fronte", orders.front());
          final JsonArray targets = new JsonArray();
          orders.territories().forEach(targets::add);
          json.add("raccolta", targets);
          json.addProperty("forza", orders.strength());
          json.addProperty("scala_terra", round1(result.landScale()));
          json.addProperty("scala_mare", round1(result.seaScale()));
          json.addProperty("mosse", moved);
          json.addProperty("avvicinate", closer);
          json.addProperty("stessa_distanza", same);
          json.addProperty("allontanate", farther);
          json.add("destinazioni", counts(movedTo));
          json.add("ferme", counts(stayed));
          diary.json(json);
        });
  }

  @Override
  public void airStaging(
      final ProData proData,
      final ProStagingOrders orders,
      final ProStagingOrders.AirResult result) {
    guard(
        () -> {
          if (!active || !"noncombat".equals(phase)) {
            return;
          }
          final int moved = result.closer() + result.same() + result.farther();
          final StringBuilder sb = new StringBuilder();
          sb.append(
              String.format(
                  Locale.ROOT,
                  "    aerei verso la raccolta %d: %d avvicinati, %d alla stessa distanza, %d"
                      + " allontanati%s%n",
                  moved,
                  result.closer(),
                  result.same(),
                  result.farther(),
                  result.units().isEmpty()
                      ? ""
                      : "; atterraggi: "
                          + result.units().entrySet().stream()
                              .map(e -> e.getKey() + " " + Italian.units(e.getValue()))
                              .collect(Collectors.joining("; "))));
          sb.append(
              "    Perche' (aerei): tra i territori dove Hard li considera al sicuro, ognuno"
                  + " riceve un bonus = forza x miglior valore aereo / (1 + distanza in volo dalla"
                  + " raccolta).\n");
          diary.text(sb.toString());
          final JsonObject json = event("ammassamento_aerei");
          json.addProperty("ordini", orders.label());
          json.addProperty("aerei", moved);
          json.addProperty("avvicinati", result.closer());
          json.addProperty("stessa_distanza", result.same());
          json.addProperty("allontanati", result.farther());
          final JsonObject dest = new JsonObject();
          result.units().forEach((t, units) -> dest.add(t, counts(units)));
          json.add("destinazioni", dest);
          diary.json(json);
        });
  }

  // ---------------------------------------------------------------- politics, garrisons

  @Override
  public void warDecision(
      final ProData proData, final GamePlayer enemy, final ProWarDecision decision) {
    guard(
        () ->
            pendingPolitics.add(
                new String[] {
                  proData.getPlayer().getName(),
                  String.valueOf(proData.getData().getSequence().getRound()),
                  "guerra a " + Italian.nation(enemy.getName()) + " " + decision.reason(),
                  enemy.getName(),
                  decision.kind().name().toLowerCase(Locale.ROOT)
                }));
  }

  /**
   * Step OPERAZIONI ANFIBIE: what the plan's amphibious operations did this turn (made before the
   * non-combat move; written when it starts, after the battle outcomes). Never changes a decision.
   */
  public void amphibiousOperations(
      final ProData proData,
      final List<OperazioniAnfibie.Rapporto> reports,
      final List<OperazioniAnfibie.Acquisto> purchases) {
    guard(
        () -> {
          if (!active || reports.isEmpty()) {
            return;
          }
          final StringBuilder sb = new StringBuilder("  Operazioni anfibie:\n");
          pendingOperationsJson.clear();
          for (final OperazioniAnfibie.Rapporto r0 : reports) {
            final OperazioniAnfibie.Rapporto r = withLandingWin(r0);
            sb.append(operationText(r));
            final List<OperazioniAnfibie.Acquisto> bought =
                purchases.stream().filter(a -> a.operazione().equals(r.operazione())).toList();
            if (!bought.isEmpty()) {
              sb.append("      acquisti chiesti nel turno: ")
                  .append(
                      String.join(
                          "; ",
                          bought.stream()
                              .map(a -> a.numero() + " " + a.categoria() + " (" + a.motivo() + ")")
                              .toList()))
                  .append('\n');
            }
            final JsonObject json = event("operazione_anfibia");
            json.addProperty("fase", "noncombat");
            json.addProperty("operazione", r.operazione());
            json.addProperty("stato", r.stato().testo());
            json.addProperty("trasporti", r.trasporti());
            json.addProperty("truppe_a_bordo", r.truppeABordo());
            json.addProperty("scorta", r.scorta());
            json.addProperty("sbarcate", r.sbarcate());
            final JsonArray on = new JsonArray();
            r.sbarcateSu().forEach(on::add);
            json.add("sbarcate_su", on);
            json.addProperty("prossimo_passo", r.prossimoPasso());
            json.addProperty("motivo", r.motivo());
            final JsonArray moves = new JsonArray();
            r.mosse().forEach(moves::add);
            json.add("mosse", moves);
            r.bersaglio().ifPresent(b -> json.addProperty("bersaglio", b));
            if (r.winStimata() >= 0) {
              json.addProperty("win_stimata", round1(r.winStimata()));
            }
            if (!r.flottaCombinata().isEmpty()) {
              json.addProperty("flotta_combinata", r.flottaCombinata());
            }
            if (!r.testaDiPonte().isEmpty()) {
              json.addProperty("testa_di_ponte", r.testaDiPonte());
            }
            r.accumulo()
                .ifPresent(
                    a -> {
                      final JsonObject b = new JsonObject();
                      b.addProperty("bersaglio", a.bersaglio());
                      b.addProperty("porto", a.porto());
                      b.addProperty("unita_porto", a.unitaPorto());
                      b.addProperty("imbarcabili", a.imbarcabili());
                      b.addProperty("trasporti", a.trasporti());
                      b.addProperty("win", round1(a.win()));
                      b.addProperty("soglia", round1(a.soglia()));
                      b.addProperty("pronto", a.pronto());
                      b.addProperty("round_senza", a.stato().roundSenza());
                      b.addProperty("stallo", a.stato().stallo());
                      json.add("accumulo", b);
                    });
            r.valutazione()
                .ifPresent(
                    v -> {
                      final JsonObject b = new JsonObject();
                      b.addProperty("territorio", v.territorio());
                      b.addProperty("testa_di_ponte", v.primo());
                      b.addProperty("rinforzo", v.secondo());
                      if (!Double.isNaN(v.winSbarco())) {
                        b.addProperty("win_sbarco", round1(v.winSbarco()));
                      }
                      b.addProperty("desiderata", round1(v.desiderata()));
                      if (!Double.isNaN(v.contrattaccoSenza())) {
                        b.addProperty("contrattacco_senza_rinforzo", round1(v.contrattaccoSenza()));
                      }
                      b.addProperty("contrattacco_dopo_rinforzo", round1(v.contrattaccoDopo()));
                      b.addProperty("soglia", round1(v.soglia()));
                      b.addProperty("rinforzi", v.rinforzi());
                      b.addProperty("tenuta", v.tenuta());
                      json.add("valutazione_testa_di_ponte", b);
                    });
            final JsonArray asked = new JsonArray();
            for (final OperazioniAnfibie.Acquisto a : bought) {
              final JsonObject o = new JsonObject();
              o.addProperty("categoria", a.categoria());
              o.addProperty("numero", a.numero());
              o.addProperty("motivo", a.motivo());
              asked.add(o);
            }
            json.add("acquisti", asked);
            pendingOperationsJson.add(json);
          }
          pendingOperationsText = sb.toString();
        });
  }

  /**
   * Step 3d-2: the delay tools of the non-combat move ("Ritardo: <strumento> in X (perche' attivo:
   * ...)"), the hunted transports and the turn's total with the units lost in the tools since the
   * last turn. Written with the amphibious operations, before the non-combat move.
   */
  public void delayTools(
      final ProData proData,
      final StrumentiRitardo.Esito result,
      final List<PianoAttivo.Caccia> hunted,
      final int sunk,
      final StrumentiRitardo.Perdite lost) {
    guard(
        () -> {
          if (!active
              || (result.azioni().isEmpty()
                  && result.note().isEmpty()
                  && hunted.isEmpty()
                  && lost.totale() == 0)) {
            return;
          }
          final StringBuilder sb =
              new StringBuilder(pendingOperationsText == null ? "" : pendingOperationsText);
          result.azioni().forEach(a -> sb.append("  ").append(a.testo()).append('\n'));
          for (final PianoAttivo.Caccia c : hunted) {
            sb.append("  Ritardo: caccia_trasporti in ")
                .append(c.zona())
                .append(" - ")
                .append(c.trasporti().size())
                .append(" trasporti nemici ")
                .append(c.perche())
                .append('\n');
          }
          if (!hunted.isEmpty()) {
            sb.append("  Ritardo: trasporti nemici affondati con la caccia: ")
                .append(sunk)
                .append('\n');
          }
          result.note().forEach(n -> sb.append("    (").append(n).append(")\n"));
          sb.append("  ").append(StrumentiRitardo.totale(result, hunted, lost)).append('\n');
          final JsonObject json = event("ritardo");
          json.addProperty("fase", "noncombat");
          final JsonArray actions = new JsonArray();
          for (final StrumentiRitardo.Azione a : result.azioni()) {
            final JsonObject o = new JsonObject();
            o.addProperty("strumento", a.strumento());
            o.addProperty("territorio", a.territorio());
            o.add("unita", counts(countTypes(a.unita())));
            o.addProperty("modo", a.modo());
            o.addProperty("perche", a.perche());
            o.addProperty("dettaglio", a.dettaglio());
            actions.add(o);
          }
          json.add("azioni", actions);
          final JsonArray h = new JsonArray();
          for (final PianoAttivo.Caccia c : hunted) {
            final JsonObject o = new JsonObject();
            o.addProperty("zona", c.zona());
            o.addProperty("trasporti", c.trasporti().size());
            o.addProperty("perche", c.perche());
            h.add(o);
          }
          json.add("caccia", h);
          json.addProperty("affondati_caccia", sunk);
          final JsonObject l = new JsonObject();
          l.addProperty("blocchi", lost.blocchi());
          l.addProperty("navi", lost.navi());
          l.addProperty("ritirata", lost.ritirata());
          json.add("persi_dal_turno_prima", l);
          final JsonArray notes = new JsonArray();
          result.note().forEach(notes::add);
          json.add("note", notes);
          pendingOperationsJson.add(json);
          pendingOperationsText = sb.toString();
        });
  }

  /** The landing's win% from this turn's combat records when the estimate has none. */
  private OperazioniAnfibie.Rapporto withLandingWin(final OperazioniAnfibie.Rapporto r) {
    if (r.valutazione().isEmpty() || !Double.isNaN(r.valutazione().get().winSbarco())) {
      return r;
    }
    final TestaDiPonte.Valutazione v = r.valutazione().get();
    final AttackRecord rec = attacks.get(v.territorio());
    if (rec == null || Double.isNaN(rec.win)) {
      return r;
    }
    final TestaDiPonte.Valutazione withWin = v.withWin(rec.win);
    final String text = r.testaDiPonte().replace(v.testo(), withWin.testo());
    return new OperazioniAnfibie.Rapporto(
        r.operazione(),
        r.nazione(),
        r.stato(),
        r.trasporti(),
        r.truppeABordo(),
        r.scorta(),
        r.sbarcate(),
        r.sbarcateSu(),
        r.prossimoPasso(),
        r.motivo(),
        r.mosse(),
        r.bersaglio(),
        r.winStimata(),
        r.flottaCombinata(),
        text,
        Optional.of(withWin),
        r.accumulo());
  }

  /**
   * Eg "Operazione Overlord USA: in rotta - trasporti 4, truppe a bordo 8, scorta 3; prossimo
   * passo: raggiungere 110 Sea Zone; motivo: ...".
   */
  static String operationText(final OperazioniAnfibie.Rapporto r) {
    final StringBuilder sb =
        new StringBuilder("    - Operazione ")
            .append(r.operazione())
            .append(": ")
            .append(r.stato().testo())
            .append(" - trasporti ")
            .append(r.trasporti())
            .append(", truppe a bordo ")
            .append(r.truppeABordo())
            .append(", scorta ")
            .append(r.scorta());
    if (r.sbarcate() > 0) {
      sb.append(", sbarcate nel turno ")
          .append(r.sbarcate())
          .append(" unita' su ")
          .append(String.join("/", r.sbarcateSu()));
    }
    sb.append("; prossimo passo: ").append(r.prossimoPasso());
    sb.append("; motivo: ").append(r.motivo().isEmpty() ? "-" : r.motivo()).append('\n');
    if (!r.flottaCombinata().isEmpty()) {
      sb.append("      flotta combinata: ").append(r.flottaCombinata()).append('\n');
    }
    if (!r.testaDiPonte().isEmpty()) {
      sb.append("      ").append(r.testaDiPonte()).append('\n');
    }
    r.accumulo()
        .ifPresent(
            a -> sb.append("      ").append(a.testo(r.operazione(), r.nazione())).append('\n'));
    if (!r.mosse().isEmpty()) {
      sb.append("      mosse: ").append(String.join("; ", r.mosse())).append('\n');
    }
    return sb.toString();
  }

  private void writeOperations() {
    if (pendingOperationsText == null || diary == null) {
      return;
    }
    diary.text(pendingOperationsText);
    pendingOperationsJson.forEach(diary::json);
    pendingOperationsText = null;
    pendingOperationsJson.clear();
  }

  /**
   * Step 3c: the block of an alliance's general staff at the start of a round (progress of its
   * plan, reading of the enemy's), written before the turn of the alliance's first nation. Only
   * while the diary is on; never changes a decision.
   */
  /**
   * Step PROVA DI VALORE: lines and events of a joint operation ({@code operazione_congiunta}).
   * Only while the diary is on; never changes a decision.
   */
  public static void jointOperation(
      final GameState data, final List<String> lines, final List<JsonObject> events) {
    if (!DiarySettings.isEnabled() || !(data instanceof GameData gameData)) {
      return;
    }
    GameDiary.forGame(gameData)
        .ifPresent(
            diary -> {
              try {
                diary.turnStarted(() -> {});
                diary.text(String.join("\n", lines));
                events.forEach(e -> diary.json(e.deepCopy()));
              } catch (final RuntimeException e) {
                ProLogger.warn("Diario Pro+: righe dell'operazione congiunta non scritte: " + e);
              }
            });
  }

  /**
   * Step STRATEGA LLM: appends to the strategist's own diary of the game ({@code stratega.txt},
   * {@code stratega.jsonl}) and rewrites {@code stratega-riepilogo.json} if {@code summary} is
   * given. Written whatever the diary switch says (it is what the player attaches); never a key in
   * it.
   */
  public static void stratega(
      final GameState data,
      final List<String> lines,
      final @Nullable JsonObject json,
      final @Nullable JsonObject summary) {
    if (!(data instanceof GameData gameData)) {
      return;
    }
    GameDiary.forGame(gameData)
        .ifPresent(
            diary -> {
              try {
                final java.nio.file.Path folder = diary.getFolder();
                if (!lines.isEmpty()) {
                  java.nio.file.Files.writeString(
                      folder.resolve("stratega.txt"),
                      String.join(System.lineSeparator(), lines) + System.lineSeparator(),
                      java.nio.charset.StandardCharsets.UTF_8,
                      java.nio.file.StandardOpenOption.CREATE,
                      java.nio.file.StandardOpenOption.APPEND);
                }
                if (json != null) {
                  java.nio.file.Files.writeString(
                      folder.resolve("stratega.jsonl"),
                      json + "\n",
                      java.nio.charset.StandardCharsets.UTF_8,
                      java.nio.file.StandardOpenOption.CREATE,
                      java.nio.file.StandardOpenOption.APPEND);
                }
                if (summary != null) {
                  java.nio.file.Files.writeString(
                      folder.resolve("stratega-riepilogo.json"),
                      new com.google.gson.GsonBuilder()
                          .setPrettyPrinting()
                          .disableHtmlEscaping()
                          .create()
                          .toJson(summary),
                      java.nio.charset.StandardCharsets.UTF_8);
                }
              } catch (final java.io.IOException | RuntimeException e) {
                ProLogger.warn("Diario Pro+: diario dello stratega non scritto: " + e);
              }
            });
  }

  /** Step STRATEGA LLM: the folder of the game's diary, if any. */
  public static Optional<java.nio.file.Path> cartella(final GameState data) {
    return data instanceof GameData gameData
        ? GameDiary.forGame(gameData).map(GameDiary::getFolder)
        : java.util.Optional.empty();
  }

  /**
   * Step PROVALLM: the state sent to the LLM at a decision point of a joint operation, as a file
   * {@code name} in the game's diary folder. Only while the diary is on.
   */
  public static void operationInput(final GameState data, final String name, final JsonObject in) {
    if (!DiarySettings.isEnabled() || !(data instanceof GameData gameData)) {
      return;
    }
    GameDiary.forGame(gameData)
        .ifPresent(
            diary -> {
              try {
                java.nio.file.Files.writeString(
                    diary.getFolder().resolve(name),
                    new com.google.gson.GsonBuilder()
                        .setPrettyPrinting()
                        .disableHtmlEscaping()
                        .create()
                        .toJson(in),
                    java.nio.charset.StandardCharsets.UTF_8);
              } catch (final java.io.IOException | RuntimeException e) {
                ProLogger.warn("Diario Pro+: ingresso della decisione non scritto: " + e);
              }
            });
  }

  public static void allianceRound(final GameState data, final Valutazione.Risultato result) {
    if (!DiarySettings.isEnabled() || !(data instanceof GameData gameData)) {
      return;
    }
    GameDiary.forGame(gameData)
        .ifPresent(
            diary -> {
              try {
                diary.turnStarted(() -> {});
                diary.text(result.testo());
                final JsonObject json = result.storico().deepCopy();
                json.addProperty("evento", "stato_maggiore_round");
                json.addProperty("alleanza", result.alleanza());
                diary.json(json);
                contractFiles(diary.getFolder(), result);
              } catch (final RuntimeException e) {
                ProLogger.warn("Diario Pro+: blocco dello stato maggiore non scritto: " + e);
              }
            });
  }

  /**
   * LLM step: the turn orders of a nation (text when the LLM was asked, event, files {@code
   * ordini-ingresso-R<N>-<nation>.json} = input and {@code ordini-R<N>-<nation>.json} = orders).
   * Only while the diary is on; never changes a decision.
   */
  public static void nationOrders(final GameState data, final OrdiniTurno.Risultato result) {
    if (!DiarySettings.isEnabled() || !(data instanceof GameData gameData)) {
      return;
    }
    GameDiary.forGame(gameData)
        .ifPresent(
            diary -> {
              try {
                if (!result.testo().isEmpty()) {
                  diary.turnStarted(() -> {});
                  diary.text(result.testo());
                }
                diary.json(result.json().deepCopy());
                final com.google.gson.Gson gson =
                    new com.google.gson.GsonBuilder()
                        .setPrettyPrinting()
                        .disableHtmlEscaping()
                        .create();
                final String suffix = "-R" + result.round() + "-" + result.nazione() + ".json";
                java.nio.file.Files.writeString(
                    diary.getFolder().resolve("ordini-ingresso" + suffix),
                    gson.toJson(result.ingresso()),
                    java.nio.charset.StandardCharsets.UTF_8);
                if (result.json().has("ordini")
                    && result.json().getAsJsonObject("ordini").has("ordini")) {
                  java.nio.file.Files.writeString(
                      diary.getFolder().resolve("ordini" + suffix),
                      gson.toJson(result.json().getAsJsonObject("ordini").get("ordini")),
                      java.nio.charset.StandardCharsets.UTF_8);
                }
              } catch (final java.io.IOException | RuntimeException e) {
                ProLogger.warn("Diario Pro+: ordini del turno non scritti: " + e);
              }
            });
  }

  /**
   * Strategic contract: {@code stato-R<N>-<alliance>.json} (the decider's input) and {@code
   * direttive-R<N>-<alliance>.json} (the directives in force) in the game's diary folder.
   */
  static void contractFiles(final java.nio.file.Path folder, final Valutazione.Risultato result) {
    final com.google.gson.Gson gson =
        new com.google.gson.GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    final String suffix = "-R" + result.round() + "-" + result.alleanza() + ".json";
    try {
      if (result.ingresso().size() > 0) {
        java.nio.file.Files.writeString(
            folder.resolve("stato" + suffix),
            gson.toJson(result.ingresso()),
            java.nio.charset.StandardCharsets.UTF_8);
      }
      if (result.storico().has(Valutazione.KEY_DIRETTIVE)) {
        java.nio.file.Files.writeString(
            folder.resolve("direttive" + suffix),
            gson.toJson(result.storico().get(Valutazione.KEY_DIRETTIVE)),
            java.nio.charset.StandardCharsets.UTF_8);
      }
    } catch (final java.io.IOException e) {
      ProLogger.warn("Diario Pro+: file del contratto non scritti: " + e);
    }
  }

  @Override
  public void realThreatDefense(
      final ProData proData,
      final List<ProThreat> defended,
      final int pusSaved,
      final int territoriesSaved) {
    guard(
        () -> {
          if (!active || !"purchase".equals(phase)) {
            return;
          }
          threatDefended = List.copyOf(defended);
          threatPusSaved = pusSaved;
          threatTerritoriesSaved = territoriesSaved;
          final JsonObject json = event("difesa_minaccia_reale");
          final JsonObject territories = new JsonObject();
          defended.forEach(t -> territories.add(t.territory(), threatJson(t)));
          json.add("difesi", territories);
          json.addProperty("pu_risparmiati", pusSaved);
          json.addProperty("territori_non_minacciati", territoriesSaved);
          diary.json(json);
        });
  }

  @Override
  public void garrisonsNotNeeded(final ProData proData, final int count) {
    guard(
        () -> {
          if (!active || !"noncombat".equals(phase)) {
            return;
          }
          diary.text(
              String.format(
                  "  Presidi non necessari (nessuno sbarco nemico possibile prima del prossimo"
                      + " turno): %d%n",
                  count));
          final JsonObject json = event("presidi_non_necessari");
          json.addProperty("territori", count);
          diary.json(json);
        });
  }

  @Override
  public void nonCombatantsMoved(
      final ProData proData,
      final List<games.strategy.triplea.ai.pro.ProNonCombatantGuard.Move> moves) {
    guard(
        () -> {
          if (!active || !"noncombat".equals(phase) || moves.isEmpty()) {
            return;
          }
          final Map<String, Integer> counts = new TreeMap<>();
          for (final var m : moves) {
            counts.merge(
                m.from().getName() + " -> " + m.to().getName() + "|" + m.unit().getType().getName(),
                1,
                Integer::sum);
          }
          final StringBuilder text =
              new StringBuilder(
                  "  Unita' non combattenti (contraeree) tolte da territori dove sarebbero rimaste"
                      + " sole contro un attacco di terra:");
          final JsonArray rows = new JsonArray();
          counts.forEach(
              (key, n) -> {
                final String[] parts = key.split("\\|", 2);
                text.append(String.format("%n    - %s: %s", parts[0], Italian.unit(parts[1], n)));
                final JsonObject row = new JsonObject();
                row.addProperty("spostamento", parts[0]);
                row.addProperty("tipo", parts[1]);
                row.addProperty("unita", n);
                rows.add(row);
              });
          diary.text(text.append(String.format("%n")).toString());
          final JsonObject json = event("non_combattenti_al_sicuro");
          json.add("spostamenti", rows);
          diary.json(json);
        });
  }

  /**
   * Eg: "minaccia reale da Gran Bretagna (in guerra): 2 fanterie, 1 caccia; URSS (guerra prevista
   * dal piano dal round 3): 3 carri".
   */
  public static String threatText(final ProThreat threat) {
    if (threat.isEmpty()) {
      return "nessuna minaccia reale";
    }
    return "minaccia reale da "
        + threat.units().entrySet().stream()
            .map(
                e ->
                    Italian.nation(e.getKey())
                        + Optional.ofNullable(threat.why().get(e.getKey()))
                            .map(w -> " (" + w + ")")
                            .orElse("")
                        + ": "
                        + Italian.units(e.getValue()))
            .collect(Collectors.joining("; "));
  }

  private static JsonObject threatJson(final ProThreat threat) {
    final JsonObject json = new JsonObject();
    threat
        .units()
        .forEach(
            (nation, units) -> {
              final JsonObject n = counts(units);
              Optional.ofNullable(threat.why().get(nation)).ifPresent(w -> n.addProperty("_", w));
              json.add(nation, n);
            });
    return json;
  }

  @Override
  public void minimumGarrisons(
      final ProData proData, final List<ProCapitalGuard.GarrisonResult> results) {
    guard(
        () -> {
          if (!active || !"noncombat".equals(phase)) {
            return;
          }
          final StringBuilder sb = new StringBuilder();
          for (final ProCapitalGuard.GarrisonResult r : results) {
            sb.append(
                String.format(
                    "  Presidio %s: minimo %d unita' di terra, %d -> %d%s%n",
                    r.territory().getName(),
                    r.required(),
                    r.before(),
                    r.after(),
                    r.moved().isEmpty()
                        ? (r.after() < r.required() ? " (nessuna unita' disponibile)" : "")
                        : " (portate: "
                            + r.moved().entrySet().stream()
                                .map(e -> Italian.units(e.getValue()) + " da " + e.getKey())
                                .collect(Collectors.joining(", "))
                            + ")"));
            if (!r.threat().isEmpty()) {
              sb.append(
                  String.format(
                      "    difendo %s: %s (sbarco)%n",
                      r.territory().getName(), threatText(r.threat())));
            }
            final JsonObject json = event("presidio");
            json.addProperty("territorio", r.territory().getName());
            json.addProperty("minimo", r.required());
            json.addProperty("prima", r.before());
            json.addProperty("dopo", r.after());
            json.add("minaccia", threatJson(r.threat()));
            final JsonObject moved = new JsonObject();
            r.moved().forEach((t, units) -> moved.add(t, counts(units)));
            json.add("portate", moved);
            diary.json(json);
          }
          diary.text(sb.toString());
        });
  }

  // ---------------------------------------------------------------- capital guard

  @Override
  public void capitalGuard(final ProData proData, final List<ProCapitalGuard.Result> results) {
    guard(
        () -> {
          if (!active || !"noncombat".equals(phase)) {
            return;
          }
          final StringBuilder sb = new StringBuilder();
          for (final ProCapitalGuard.Result r : results) {
            sb.append(capitalGuardText(r));
            final JsonObject json = event("capitale");
            json.addProperty("territorio", r.capital().getName());
            json.addProperty("soglia", r.threshold());
            json.addProperty("rischio_prima", round1(r.riskBefore()));
            json.addProperty("rischio", round1(r.riskAfter()));
            json.addProperty("guarnigione_prima", r.garrisonBefore());
            json.addProperty("guarnigione", r.garrisonAfter());
            json.add("trattenute", counts(r.kept()));
            final JsonObject back = new JsonObject();
            r.broughtBack().forEach((t, units) -> back.add(t, counts(units)));
            json.add("riportate", back);
            json.addProperty("non_difendibile", r.hopeless());
            diary.json(json);
          }
          diary.text(sb.toString());
        });
  }

  /**
   * Eg: "Capitale: rischio stimato 34% -> 21% (soglia 25%), guarnigione 6 -> 9 unita' (trattenute:
   * 2 fanterie; riportate: 1 artiglieria da Poland)".
   */
  public static String capitalGuardText(final ProCapitalGuard.Result r) {
    final boolean changed = !r.kept().isEmpty() || !r.broughtBack().isEmpty();
    final String risk =
        changed
            ? Italian.percent(r.riskBefore()) + " -> " + Italian.percent(r.riskAfter())
            : Italian.percent(r.riskAfter());
    final String garrison =
        changed ? r.garrisonBefore() + " -> " + r.garrisonAfter() : "" + r.garrisonAfter();
    final List<String> actions = new ArrayList<>();
    if (!r.kept().isEmpty()) {
      actions.add("trattenute: " + Italian.units(r.kept()));
    }
    if (!r.broughtBack().isEmpty()) {
      actions.add(
          "riportate: "
              + r.broughtBack().entrySet().stream()
                  .map(e -> Italian.units(e.getValue()) + " da " + e.getKey())
                  .collect(Collectors.joining(", ")));
    }
    if (r.hopeless() && !changed) {
      actions.add(
          r.riskBefore() > r.threshold()
              ? "non difendibile: anche con tutte le unita' che possono arrivare il rischio resta"
                  + " sopra il "
                  + Italian.percent(ProCapitalGuard.HOPELESS)
                  + ", nessuna modifica"
              : "nessuna azione");
    } else if (r.riskAfter() > r.threshold()) {
      actions.add(
          "resta sopra la soglia con tutte le unita' disponibili: al prossimo acquisto la difesa"
              + " della capitale viene prima del mix del piano");
    } else if (!changed) {
      actions.add("nessuna azione: sotto la soglia");
    }
    final String line =
        String.format(
            "  Capitale %s: rischio stimato %s (soglia %s), guarnigione %s unita' (%s)%n",
            r.capital().getName(),
            risk,
            Italian.percent(r.threshold()),
            garrison,
            String.join("; ", actions));
    return changed && r.threat() != null && !r.threat().isEmpty()
        ? line
            + String.format("    difendo %s: %s%n", r.capital().getName(), threatText(r.threat()))
        : line;
  }

  /** Eg: "Poland 4 (Est, distanza 0, bonus +12)". */
  private String stagingPlaces(
      final Map<String, Integer> counts,
      final ProData proData,
      final ProStagingOrders.Result result) {
    final Optional<PianoAttivo> plan =
        ProPlusTuning.unwrap(ai.getProData().getTuning()) instanceof ProPlusTuning tuning
            ? tuning.plan(proData.getData(), proData.getPlayer())
            : Optional.empty();
    return counts.entrySet().stream()
        .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
        .map(
            e -> {
              final Territory t = proData.getData().getMap().getTerritoryOrNull(e.getKey());
              final StringBuilder sb =
                  new StringBuilder(e.getKey()).append(' ').append(e.getValue());
              if (t != null) {
                sb.append(" (");
                plan.ifPresent(p -> sb.append(p.fronte(t)).append(", "));
                final Integer d = result.distance().get(t);
                sb.append(d == null ? "lontano" : "distanza " + d);
                final Double bonus = result.bonus().get(t);
                if (bonus != null) {
                  sb.append(", bonus +").append(Italian.number(bonus));
                }
                sb.append(')');
              }
              return sb.toString();
            })
        .collect(Collectors.joining(", "));
  }

  // ---------------------------------------------------------------- combat plan

  @Override
  public void combatPlanStart(final ProData proData) {
    guard(
        () -> {
          ignorePlan =
              !active
                  || "bid".equals(phase)
                  || (planFrozen && "purchase".equals(phase))
                  || attacksWritten;
          if (ignorePlan) {
            return;
          }
          attacks = new LinkedHashMap<>();
          alive = new LinkedHashSet<>();
          raids.clear();
        });
  }

  @Override
  public void attackCandidates(
      final ProData proData,
      final Collection<ProTerritory> all,
      final Collection<ProTerritory> kept) {
    guard(
        () -> {
          if (ignorePlan) {
            return;
          }
          final Set<ProTerritory> keptSet = Collections.newSetFromMap(new IdentityHashMap<>());
          keptSet.addAll(kept);
          for (final ProTerritory patd : sortedByName(all)) {
            final AttackRecord rec = newRecord(proData, patd);
            if (keptSet.contains(patd)) {
              alive.add(rec.territory);
            } else {
              rec.dropReason =
                  rec.maxWin < rec.minimum || !patd.isStrafing()
                      ? "below_minimum"
                      : "strafe_not_enough";
            }
          }
        });
  }

  @Override
  public void attackPriority(
      final ProData proData,
      final ProTerritory patd,
      final double victoryCityPart,
      final double planPart) {
    guard(
        () -> {
          if (ignorePlan) {
            return;
          }
          final AttackRecord rec = record(proData, patd);
          update(rec, patd);
          rec.priority = patd.getValue();
          rec.priorityVictoryCity = victoryCityPart;
          rec.priorityPlan = planPart;
        });
  }

  @Override
  public void attackDropped(final ProData proData, final ProTerritory patd, final String reason) {
    guard(
        () -> {
          if (ignorePlan) {
            return;
          }
          final AttackRecord rec = record(proData, patd);
          update(rec, patd);
          if (alive.remove(rec.territory) || !rec.isDropped()) {
            rec.dropReason = UNITS_NOT_WORTH.equals(reason) ? notWorthReason(rec) : reason;
          }
        });
  }

  @Override
  public void attackWorth(
      final ProData proData,
      final ProTerritory patd,
      final ProAttackWorth worth,
      @Nullable final String keptBy) {
    guard(
        () -> {
          if (ignorePlan) {
            return;
          }
          final AttackRecord rec = record(proData, patd);
          AttackRecord.ProPlusInfo proPlus = null;
          if (worth.hardDrops()
              && ProPlusTuning.unwrap(proData.getTuning()) instanceof ProPlusTuning) {
            final ProPlusTuning.UnworthAttackCheck check = ProPlusTuning.check(proData, worth);
            final RiskLevel level = check.level();
            proPlus =
                new AttackRecord.ProPlusInfo(
                    level.getLabel(),
                    level.keepsAttacksNotWorthIt(),
                    level.getCounterAttackWeight(),
                    level.getValueTolerance(),
                    check.riskValue(),
                    check.desired(),
                    check.objectiveTarget(),
                    check.planRule(),
                    check.objectiveMinWin(),
                    level.getObjectiveCostLimit());
          }
          rec.worth =
              new AttackRecord.WorthInfo(
                  worth.winPercentage(),
                  worth.landUnitRemaining(),
                  worth.capturesTooRarely(),
                  worth.neutral(),
                  worth.canHold(),
                  worth.counterWinPercentage(),
                  worth.tuvSwing(),
                  worth.territoryValue(),
                  worth.counterTuvSwing(),
                  worth.attackValue(),
                  worth.hardDrops(),
                  keptBy,
                  proPlus,
                  ProPlusTuning.KEPT_BY_BRIDGEHEAD.equals(keptBy)
                          && ProPlusTuning.unwrap(proData.getTuning())
                              instanceof ProPlusTuning tuning
                      ? Optional.ofNullable(
                              tuning
                                  .bridgeheads(
                                      proData.getPlayer(),
                                      proData.getData().getSequence().getRound())
                                  .get(worth.territory().getName()))
                          .map(TestaDiPonte.Valutazione::testo)
                          .orElse(null)
                      : null);
        });
  }

  @Override
  public void attackUnitsCleared(
      final ProData proData,
      final ProTerritory patd,
      final String reason,
      final double enemyTuvSwing,
      final double attackValue) {
    guard(
        () -> {
          if (ignorePlan) {
            return;
          }
          final AttackRecord rec = record(proData, patd);
          rec.clearedReason = reason;
          rec.clearedEnemyTuvSwing = enemyTuvSwing;
          rec.clearedAttackValue = attackValue;
        });
  }

  @Override
  public void landingTransports(
      final ProData proData, final ProTerritory patd, final String detail) {
    guard(
        () -> {
          if (ignorePlan) {
            return;
          }
          record(proData, patd).transportsAfterLanding = detail;
        });
  }

  /** The precise reason behind "units_not_worth", from the last check of the attack. */
  private static String notWorthReason(final AttackRecord rec) {
    final AttackRecord.WorthInfo w = rec.worth;
    if (w == null) {
      return UNITS_NOT_WORTH;
    }
    if (w.capturesTooRarely()) {
      return w.win() < rec.minimum ? "units_win_rarely" : "units_no_land_unit";
    }
    if (w.neutral() && !w.canHold()) {
      return "units_neutral_cant_hold";
    }
    return "units_negative_value";
  }

  @Override
  public void attackStage(
      final ProData proData, final String stage, final Collection<ProTerritory> planned) {
    guard(
        () -> {
          if (ignorePlan) {
            return;
          }
          final Set<String> names = new LinkedHashSet<>();
          for (final ProTerritory patd : planned) {
            final AttackRecord rec = record(proData, patd);
            update(rec, patd);
            if (rec.isDropped()) {
              rec.dropReason = null;
              rec.readded = true;
            }
            names.add(rec.territory);
          }
          for (final String name : alive) {
            if (!names.contains(name)) {
              attacks.get(name).dropReason = "stage_" + stage;
            }
          }
          alive = names;
        });
  }

  @Override
  public void attackPlan(final ProData proData, final Map<Territory, ProTerritory> attackMap) {
    guard(
        () -> {
          if (ignorePlan) {
            return;
          }
          final GamePlayer player = proData.getPlayer();
          for (final ProTerritory patd : sortedByName(attackMap.values())) {
            final Territory t = patd.getTerritory();
            final List<Unit> units = attackingUnits(patd);
            if (!patd.getBombers().isEmpty()) {
              final AttackRecord raid = new AttackRecord(t.getName());
              raid.owner = t.getOwner().getName();
              raid.bombers = patd.getBombers().size();
              raid.attackers.putAll(countTypes(patd.getBombers()));
              raids.add(raid);
            }
            if (units.isEmpty() || !isEnemyTarget(t, player)) {
              continue;
            }
            final AttackRecord rec = record(proData, patd);
            update(rec, patd);
            if (rec.isDropped()) {
              rec.dropReason = null;
              rec.readded = true;
            }
            rec.attackers.clear();
            rec.attackers.putAll(countTypes(units));
            rec.planned = true;
            alive.add(rec.territory);
          }
          for (final String name : alive) {
            final AttackRecord rec = attacks.get(name);
            if (!rec.planned) {
              rec.dropReason =
                  rec.clearedReason != null && !rec.clearedReason.startsWith("kept_")
                      ? rec.clearedReason
                      : "final_checks";
            }
          }
          alive.removeIf(name -> attacks.get(name).isDropped());
          neutralsNotConsidered = neutralsNotConsidered(proData);
          if ("purchase".equals(phase)) {
            planFrozen = true;
          }
        });
  }

  private static List<Unit> attackingUnits(final ProTerritory patd) {
    final List<Unit> units = new ArrayList<>(patd.getUnits());
    patd.getAmphibAttackMap()
        .forEach(
            (transport, cargo) -> {
              units.add(transport);
              units.addAll(cargo);
            });
    return units;
  }

  private static boolean isEnemyTarget(final Territory t, final GamePlayer player) {
    return t.isWater()
        ? t.anyUnitsMatch(Matches.enemyUnit(player))
        : Matches.isTerritoryEnemy(player).test(t);
  }

  private AttackRecord record(final ProData proData, final ProTerritory patd) {
    final AttackRecord rec = attacks.get(patd.getTerritory().getName());
    return rec != null ? rec : newRecord(proData, patd);
  }

  private AttackRecord newRecord(final ProData proData, final ProTerritory patd) {
    final Territory t = patd.getTerritory();
    final GamePlayer player = proData.getPlayer();
    final AttackRecord rec = new AttackRecord(t.getName());
    rec.owner = t.getOwner().getName();
    rec.water = t.isWater();
    rec.neutral = isNeutral(proData.getData(), t);
    rec.desired = proData.getAttackWinPercentage(t);
    rec.minimum = proData.getAttackMinWinPercentage(t);
    if (ProPlusTuning.unwrap(proData.getTuning()) instanceof ProPlusTuning) {
      rec.risk = ProPlusTuning.riskLevel(proData, t).getLabel();
      final Optional<PianoAttivo> plan = ProPlusTuning.planOf(proData);
      plan.ifPresent(
          p -> {
            rec.front = p.fronte(t);
            rec.planObjective = !isNeutral(proData.getData(), t) && p.isObiettivo(t);
          });
    }
    final ProBattleResult max = patd.getMaxBattleResult();
    if (max != null) {
      rec.maxWin = max.getWinPercentage();
      rec.tuvSwing = max.getTuvSwing();
    }
    final List<Unit> maxAttackers = new ArrayList<>(patd.getMaxUnits());
    maxAttackers.addAll(patd.getMaxAmphibUnits());
    rec.maxAttackers.putAll(countTypes(maxAttackers));
    rec.defenders.putAll(countTypes(withoutInfrastructure(patd.getMaxEnemyDefenders(player))));
    rec.value = ProTerritoryValueUtils.findTerritoryAttackValue(proData, player, t);
    final int isEnemyFactory =
        ProMatches.territoryHasInfraFactoryAndIsEnemyLand(player).test(t) ? 1 : 0;
    rec.valueProduction = 3.0 * TerritoryAttachment.getProduction(t) * (isEnemyFactory + 1);
    rec.valueVictoryCity = 3.0 * ProTerritoryValueUtils.victoryCityValue(proData, t);
    rec.valueNeutral = rec.value - rec.valueProduction - rec.valueVictoryCity;
    update(rec, patd);
    attacks.put(rec.territory, rec);
    return rec;
  }

  private static void update(final AttackRecord rec, final ProTerritory patd) {
    rec.amphib = patd.isNeedAmphibUnits();
    rec.strafing = patd.isStrafing();
    rec.canHold = patd.isCanHold();
    if (patd.getValue() != 0 || !Double.isNaN(rec.priority)) {
      rec.priority = patd.getValue();
    }
    final ProBattleResult result = patd.getBattleResult();
    if (result != null) {
      rec.win = result.getWinPercentage();
      rec.tuvSwing = result.getTuvSwing();
    }
  }

  /**
   * Neutral for the diary: land the Pro AI counts as neutral, or land owned by a player outside the
   * map's main alliances (WW2 Europe 1940: Neutral_True, Neutral_Axis, Neutral_Allies).
   */
  static boolean isNeutral(final GameState data, final Territory t) {
    if (t.isWater()) {
      return false;
    }
    return ProUtils.isNeutralLand(t)
        || (!t.getOwner().isNull() && ProPlusSettings.allianceOf(data, t.getOwner()).isEmpty());
  }

  /** Neutral land with units next to my land that the AI could not even consider attacking. */
  private List<String> neutralsNotConsidered(final ProData proData) {
    final GamePlayer player = proData.getPlayer();
    final Set<String> result = new LinkedHashSet<>();
    for (final Territory t : proData.getData().getMap().getTerritories()) {
      if (!isNeutral(proData.getData(), t) || t.getUnitCollection().isEmpty()) {
        continue;
      }
      if (attacks.containsKey(t.getName())) {
        continue;
      }
      final boolean nextToMine =
          proData.getData().getMap().getNeighbors(t).stream()
              .anyMatch(n -> !n.isWater() && n.isOwnedBy(player));
      if (nextToMine) {
        result.add(t.getName() + " [" + t.getOwner().getName() + "]");
      }
    }
    return new ArrayList<>(result);
  }

  // ---------------------------------------------------------------- execution and outcome

  private void checkExecuted(final GameState data) {
    final GamePlayer player = data.getPlayerList().getPlayerId(playerName);
    if (player == null) {
      return;
    }
    final BattleTracker tracker = data.getBattleDelegate().getBattleTracker();
    final TuvCostsCalculator costs = new TuvCostsCalculator();
    for (final AttackRecord rec : attacks.values()) {
      if (!rec.planned || rec.isDropped()) {
        continue;
      }
      final Territory t = data.getMap().getTerritoryOrNull(rec.territory);
      if (t == null) {
        continue;
      }
      final boolean pending = tracker.getPendingBattle(t, BattleType.NORMAL) != null;
      final boolean conquered = tracker.wasConquered(t);
      final List<Unit> mine = t.getMatches(Matches.unitIsOwnedBy(player));
      rec.executed = pending || conquered || !mine.isEmpty();
      if (!rec.executed) {
        rec.outcome = "non eseguito";
        continue;
      }
      for (final Unit u : mine) {
        rec.attackerUnits.add(unitInfo(u, costs));
      }
      for (final Unit u : withoutInfrastructure(t.getMatches(Matches.enemyUnit(player)))) {
        rec.defenderUnits.add(unitInfo(u, costs));
      }
      if (pending) {
        pendingOutcomes.add(rec);
      } else {
        rec.outcome = conquered ? "VITTORIA (senza battaglia)" : "nessuna battaglia";
      }
    }
  }

  private static AttackRecord.UnitInfo unitInfo(final Unit u, final TuvCostsCalculator costs) {
    final IntegerMap<UnitType> map = costs.getCostsForTuv(u.getOwner());
    return new AttackRecord.UnitInfo(u.getId(), u.getType().getName(), map.getInt(u.getType()));
  }

  private void resolveOutcomes(final GameState data) {
    if (pendingOutcomes.isEmpty() || diary == null) {
      return;
    }
    final GamePlayer player = data.getPlayerList().getPlayerId(playerName);
    final Set<UUID> onMap = new HashSet<>();
    for (final Territory t : data.getMap().getTerritories()) {
      for (final Unit u : t.getUnits()) {
        onMap.add(u.getId());
      }
    }
    final StringBuilder sb =
        new StringBuilder("  Esito reale delle battaglie (stima -> risultato):\n");
    int won = 0;
    double expected = 0;
    for (final AttackRecord rec : pendingOutcomes) {
      final Territory t = data.getMap().getTerritoryOrNull(rec.territory);
      if (t == null || player == null) {
        continue;
      }
      final Set<UUID> here =
          t.getUnits().stream().map(Unit::getId).collect(Collectors.toCollection(HashSet::new));
      final int attackersBefore = rec.attackerUnits.size();
      final int attackersHere =
          (int) rec.attackerUnits.stream().filter(u -> here.contains(u.id())).count();
      final int attackersDead =
          (int) rec.attackerUnits.stream().filter(u -> !onMap.contains(u.id())).count();
      final int attackersRetreated = attackersBefore - attackersHere - attackersDead;
      final int defendersBefore = rec.defenderUnits.size();
      final int defendersLeft =
          (int) rec.defenderUnits.stream().filter(u -> here.contains(u.id())).count();
      final int tuvAttackersLost =
          rec.attackerUnits.stream()
              .filter(u -> !onMap.contains(u.id()))
              .mapToInt(u -> u.tuv())
              .sum();
      final int tuvDefendersLost =
          rec.defenderUnits.stream()
              .filter(u -> !onMap.contains(u.id()))
              .mapToInt(u -> u.tuv())
              .sum();
      final boolean enemyLeft = t.anyUnitsMatch(Matches.enemyUnit(player));
      final boolean win;
      if (t.isWater()) {
        win = !enemyLeft && attackersHere > 0;
      } else {
        win =
            t.isOwnedBy(player)
                || (!t.getOwner().isNull()
                    && data.getRelationshipTracker().isAllied(player, t.getOwner())
                    && !rec.owner.equals(t.getOwner().getName()));
      }
      final Optional<String> seaBattle =
          attackersHere == 0 && !win && rec.amphib && tuvDefendersLost == 0
              ? seaBattleNextTo(data, player, t)
              : Optional.empty();
      final String outcome;
      if (win) {
        outcome = t.isWater() ? "VITTORIA (zona ripulita)" : "VITTORIA (conquistato)";
        won++;
      } else if (seaBattle.isPresent() && attackersRetreated == 0) {
        outcome =
            "PERSI IN MARE (battaglia navale in "
                + seaBattle.get()
                + " prima dello sbarco, es. aerei nemici in scramble: trasporti affondati col"
                + " carico)";
      } else if (seaBattle.isPresent()) {
        outcome =
            "SBARCO ANNULLATO (battaglia navale in "
                + seaBattle.get()
                + " prima dello sbarco: unita' rimaste sui trasporti)";
      } else if (attackersHere == 0 && attackersRetreated > 0) {
        outcome = "RITIRATA";
      } else if (attackersHere == 0) {
        outcome = "SCONFITTA";
      } else {
        outcome = "NON RIUSCITO (restano difensori o solo aerei)";
      }
      rec.outcome = outcome;
      final double estimated = Double.isNaN(rec.win) ? rec.maxWin : rec.win;
      expected += Double.isNaN(estimated) ? 0 : estimated / 100;
      final int realSwing = tuvDefendersLost - tuvAttackersLost;
      sb.append(
          String.format(
              Locale.ROOT,
              "    - %s%s: stimata %s -> %s; attaccanti %d -> %d%s, difensori %d -> %d;"
                  + " TUV stimato %s, reale %+d%n",
              rec.territory,
              rec.neutral ? " (NEUTRALE)" : "",
              Italian.percent(estimated),
              outcome,
              attackersBefore,
              attackersHere,
              attackersRetreated > 0 ? " (" + attackersRetreated + " ritirati)" : "",
              defendersBefore,
              defendersLeft,
              Double.isNaN(rec.tuvSwing) ? "?" : String.format(Locale.ROOT, "%+.0f", rec.tuvSwing),
              realSwing));
      final JsonObject json = event("esito_battaglia");
      json.addProperty("territorio", rec.territory);
      json.addProperty("neutrale", rec.neutral);
      json.addProperty("win_stimata", round1(estimated));
      json.addProperty("esito", outcome);
      json.addProperty("vinta", win);
      json.addProperty("attaccanti_prima", attackersBefore);
      json.addProperty("attaccanti_dopo", attackersHere);
      json.addProperty("attaccanti_ritirati", attackersRetreated);
      json.addProperty("difensori_prima", defendersBefore);
      json.addProperty("difensori_dopo", defendersLeft);
      json.addProperty("tuv_swing_stimato", round1(rec.tuvSwing));
      json.addProperty("tuv_swing_reale", realSwing);
      diary.json(json);
    }
    sb.append(
        String.format(
            Locale.ROOT,
            "    Totale: %d %s, vinte %d, attese %.1f (somma delle win%% stimate)%n",
            pendingOutcomes.size(),
            pendingOutcomes.size() == 1 ? "battaglia" : "battaglie",
            won,
            expected));
    pendingOutcomes.clear();
    diary.text(sb.toString());
  }

  /**
   * A sea zone next to {@code t} where {@code player} fought a battle as attacker this round: the
   * battle before a landing (step 3c-bis), eg. against enemy air scrambled to the unload zone. A
   * lost one sinks the transports with their cargo; a retreat takes the cargo back to sea.
   */
  private static Optional<String> seaBattleNextTo(
      final GameState data, final GamePlayer player, final Territory t) {
    final BattleRecordsList list = data.getBattleRecordsList();
    if (list == null) {
      return Optional.empty();
    }
    final BattleRecords records = list.getBattleRecordsMapCopy().get(data.getSequence().getRound());
    if (records == null) {
      return Optional.empty();
    }
    final var mine = BattleRecords.getRecordsForPlayerId(player, records);
    return data.getMap().getNeighbors(t, Matches.territoryIsWater()).stream()
        .filter(
            zone ->
                BattleRecords.getWereThereBattlesInTerritoriesMatching(
                    mine, player, null, "any", Set.of(zone)))
        .map(Territory::getName)
        .sorted()
        .findFirst();
  }

  // ---------------------------------------------------------------- text of the attack plan

  private void writeAttacks(final GameState data) {
    if (attacksWritten || diary == null) {
      return;
    }
    attacksWritten = true;
    final List<AttackRecord> all = new ArrayList<>(attacks.values());
    final List<AttackRecord> executed =
        sorted(
            all.stream()
                .filter(r -> r.planned && !r.isDropped() && !Boolean.FALSE.equals(r.executed)));
    final List<AttackRecord> notExecuted =
        sorted(all.stream().filter(r -> r.planned && Boolean.FALSE.equals(r.executed)));
    final List<AttackRecord> dropped = sorted(all.stream().filter(AttackRecord::isDropped));
    final StringBuilder sb = new StringBuilder();
    sb.append("  Attacchi eseguiti:").append(executed.isEmpty() ? " nessuno" : "").append('\n');
    executed.forEach(r -> sb.append("    - ").append(executedLine(r)).append('\n'));
    if (!notExecuted.isEmpty()) {
      sb.append("  Attacchi pianificati ma non eseguiti (mossa rifiutata):\n");
      notExecuted.forEach(r -> sb.append("    - ").append(executedLine(r)).append('\n'));
    }
    if (!raids.isEmpty()) {
      sb.append("  Bombardamenti strategici: ");
      sb.append(
          raids.stream()
              .map(r -> r.territory + " (" + Italian.units(r.attackers) + ")")
              .collect(Collectors.joining("; ")));
      sb.append('\n');
    }
    sb.append("  Attacchi scartati:").append(dropped.isEmpty() ? " nessuno" : "").append('\n');
    dropped.forEach(r -> sb.append("    - ").append(droppedLine(r)).append('\n'));
    for (final AttackRecord r : all) {
      diary.json(attackJson(r));
    }
    writeObjectives(sb, data);
    writeNeutrals(sb, all);
    diary.text(sb.toString());
  }

  private static List<AttackRecord> sorted(final Stream<AttackRecord> records) {
    return records
        .sorted(
            Comparator.comparingDouble(
                    (AttackRecord r) -> Double.isNaN(r.priority) ? -1e9 : r.priority)
                .reversed()
                .thenComparing(
                    Comparator.comparingDouble((AttackRecord r) -> nanLow(r.maxWin)).reversed())
                .thenComparing(r -> r.territory))
        .toList();
  }

  private static double nanLow(final double d) {
    return Double.isNaN(d) ? -1 : d;
  }

  private String executedLine(final AttackRecord r) {
    final StringBuilder sb = new StringBuilder();
    sb.append(r.territory).append(owner(r)).append(": vittoria stimata ");
    sb.append(Double.isNaN(r.win) ? "n/d" : Italian.percent(r.win));
    sb.append(" (soglia desiderata ").append(Italian.percent(r.desired));
    sb.append(", max possibile ").append(Italian.percent(r.maxWin)).append(')');
    sb.append(", ").append(valueText(r));
    sb.append(tags(r));
    if (r.worth != null && r.worth.keptBy() != null) {
      sb.append("; ").append(keptText(r.worth));
    }
    if ("kept_transports_after_landing".equals(r.clearedReason)
        && r.transportsAfterLanding != null
        && !r.transportsAfterLanding.startsWith("perdita attesa 0.0 ")) {
      sb.append("; trasporti dopo lo sbarco: ").append(r.transportsAfterLanding);
    }
    if ("kept_transports_exposed".equals(r.clearedReason)) {
      sb.append("; trasporti esposti ma tenuto da Pro+ (regola obiettivo o testa di ponte): ")
          .append(transportsText(r));
    }
    sb.append("; attaccanti: ").append(Italian.units(r.attackers));
    sb.append("; difensori: ").append(Italian.units(r.defenders));
    return sb.toString();
  }

  private String droppedLine(final AttackRecord r) {
    final StringBuilder sb = new StringBuilder();
    sb.append(r.territory).append(owner(r)).append(": ");
    if ("below_minimum".equals(r.dropReason)) {
      sb.append("win% max ")
          .append(Italian.percent(r.maxWin))
          .append(" < soglia minima ")
          .append(Italian.percent(r.minimum));
    } else {
      sb.append("win% max ").append(Italian.percent(r.maxWin));
      if (!Double.isNaN(r.win)) {
        sb.append(", con le unita' assegnate ").append(Italian.percent(r.win));
        if (r.win < r.desired) {
          sb.append(" < desiderata ").append(Italian.percent(r.desired));
        }
      }
      sb.append(" - ").append(Italian.reason(r.dropReason));
      if (r.dropReason != null && r.dropReason.startsWith("units_") && r.worth != null) {
        sb.append(": ").append(worthText(r, r.worth));
      } else if ("transports_after_landing".equals(r.dropReason)
          && r.transportsAfterLanding != null) {
        sb.append(": ").append(r.transportsAfterLanding);
      } else if ("transports_exposed".equals(r.dropReason)
          && !Double.isNaN(r.clearedEnemyTuvSwing)) {
        sb.append(": ").append(transportsText(r));
      }
    }
    sb.append("; ").append(valueText(r)).append(tags(r));
    return sb.toString();
  }

  private static String transportsText(final AttackRecord r) {
    return "TUV nemico atteso contro i trasporti 0.75 x "
        + Italian.number(r.clearedEnemyTuvSwing)
        + " = "
        + Italian.number(0.75 * r.clearedEnemyTuvSwing)
        + " contro valore sbarco "
        + Italian.number(r.clearedAttackValue)
        + " (TUV battaglia + produzione; victory city non contate), TUV perso atteso "
        + Italian.number(
            ProPlusTuning.exposedTransportsCost(r.clearedEnemyTuvSwing, r.clearedAttackValue));
  }

  /** The numbers of the last check "worth it with the units assigned", for a dropped attack. */
  private static String worthText(final AttackRecord r, final AttackRecord.WorthInfo w) {
    final StringBuilder sb = new StringBuilder();
    switch (r.dropReason) {
      case "units_win_rarely" ->
          sb.append("win% ")
              .append(Italian.percent(w.win()))
              .append(" < minima ")
              .append(Italian.percent(r.minimum));
      case "units_no_land_unit" ->
          sb.append("win% ")
              .append(Italian.percent(w.win()))
              .append(" ma in media sopravvivono solo aerei/navi");
      case "units_neutral_cant_hold" -> sb.append(counterText(w));
      default -> {
        sb.append("valore ")
            .append(signed(w.attackValue()))
            .append(" = 1 + TUV battaglia ")
            .append(signed(w.tuvSwing()))
            .append(" + territorio ")
            .append(Italian.number(w.territoryValue()))
            .append(" x win ")
            .append(Italian.percent(w.win()))
            .append(" - 2/3 x contrattacco ")
            .append(Italian.number(w.counterTuv()));
        if (!w.canHold()) {
          sb.append("; non tenibile: ").append(counterText(w));
        }
        sb.append("; TUV atteso (battaglia - contrattacco) ").append(signed(-w.expectedTuvCost()));
        if (w.proPlus() != null) {
          sb.append("; ").append(proPlusText(w, w.proPlus()));
        }
      }
    }
    return sb.toString();
  }

  private static String counterText(final AttackRecord.WorthInfo w) {
    return Double.isNaN(w.counterWin())
        ? "nessun contrattacco nemico possibile"
        : "contrattacco nemico stimato vince "
            + Italian.percent(w.counterWin())
            + " (TUV nemico +"
            + Italian.number(w.counterTuv())
            + ")";
  }

  /** Why the Pro+ rules didn't keep an attack Hard drops for its value. */
  private static String proPlusText(
      final AttackRecord.WorthInfo w, final AttackRecord.ProPlusInfo p) {
    final StringBuilder sb = new StringBuilder("Pro+ ").append(p.level()).append(": ");
    if (!p.levelKeeps()) {
      return sb.append("scarta come Hard").toString();
    }
    if (w.win() < p.desired()) {
      return sb.append("win% ")
          .append(Italian.percent(w.win()))
          .append(" < desiderata ")
          .append(Italian.percent(p.desired()))
          .append(", nessuna tolleranza")
          .toString();
    }
    sb.append("valore col peso contrattacco ")
        .append(Italian.number(p.counterWeight()))
        .append(" = ")
        .append(signed(p.riskValue()))
        .append(" < -")
        .append(Italian.number(p.tolerance()))
        .append(" (tolleranza)");
    sb.append(p.planRule() ? "; regola obiettivo del piano: " : "; regola VC/obiettivo: ");
    if (!p.objectiveTarget()) {
      sb.append(p.planRule() ? "non e' obiettivo del piano" : "non e' VC ne' obiettivo nazionale");
    } else if (w.win() < p.objectiveMinWin()) {
      sb.append("win% ")
          .append(Italian.percent(w.win()))
          .append(" < ")
          .append(Italian.percent(p.objectiveMinWin()));
    } else {
      sb.append("TUV perso atteso ")
          .append(Italian.number(w.expectedTuvCost()))
          .append(" > limite ")
          .append(Italian.number(p.costLimit()));
    }
    return sb.toString();
  }

  /** For an attack Pro+ keeps although Hard would drop it: which rule and its numbers. */
  private static String keptText(final AttackRecord.WorthInfo w) {
    final AttackRecord.ProPlusInfo p = w.proPlus();
    final StringBuilder sb = new StringBuilder("tenuto da Pro+");
    if (p != null) {
      sb.append(' ').append(p.level());
    }
    sb.append(" (Hard lo scarterebbe: valore ").append(signed(w.attackValue()));
    if (!w.canHold()) {
      sb.append(", non tenibile: ").append(counterText(w));
    }
    sb.append(") - ");
    if (ProPlusTuning.KEPT_BY_RISK.equals(w.keptBy()) && p != null) {
      sb.append("tolleranza al rischio: valore col peso contrattacco ")
          .append(Italian.number(p.counterWeight()))
          .append(" = ")
          .append(signed(p.riskValue()))
          .append(" >= -")
          .append(Italian.number(p.tolerance()));
    } else if (ProPlusTuning.KEPT_BY_BRIDGEHEAD.equals(w.keptBy())) {
      sb.append("testa di ponte: ")
          .append(
              w.testaDiPonte() == null ? "rinforzo alleato nello stesso round" : w.testaDiPonte());
    } else if (ProPlusTuning.KEPT_BY_OBJECTIVE.equals(w.keptBy()) && p != null) {
      sb.append(p.planRule() ? "regola obiettivo del piano: win% " : "regola VC/obiettivo: win% ")
          .append(Italian.percent(w.win()))
          .append(" >= ")
          .append(Italian.percent(p.objectiveMinWin()))
          .append(", TUV perso atteso ")
          .append(Italian.number(w.expectedTuvCost()))
          .append(" <= ")
          .append(Italian.number(p.costLimit()));
    } else {
      sb.append(w.keptBy());
    }
    return sb.toString();
  }

  private static String signed(final double value) {
    final String n = Italian.number(value);
    return value >= 0 && !n.startsWith("-") ? "+" + n : n;
  }

  private static String owner(final AttackRecord r) {
    if (r.water) {
      return " [mare]";
    }
    return " [" + (r.neutral ? "NEUTRALE " : "") + Italian.nation(r.owner) + "]";
  }

  private static String valueText(final AttackRecord r) {
    final StringBuilder sb = new StringBuilder();
    if (!Double.isNaN(r.priority)) {
      sb.append("priorita' ").append(Italian.number(r.priority));
      sb.append(" (quota VC ").append(Italian.number(r.priorityVictoryCity));
      if (r.priorityPlan != 0) {
        sb.append(", quota piano ").append(Italian.number(r.priorityPlan));
      }
      sb.append("), ");
    }
    sb.append("valore ").append(Italian.number(r.value));
    sb.append(" (di cui VC ").append(Italian.number(r.valueVictoryCity));
    if (r.valueNeutral != 0) {
      sb.append(", costo neutrale ").append(Italian.number(r.valueNeutral));
    }
    sb.append(')');
    return sb.toString();
  }

  private static String tags(final AttackRecord r) {
    final List<String> tags = new ArrayList<>();
    if (r.front != null) {
      tags.add("fronte " + r.front);
    }
    if (r.risk != null && r.front != null) {
      tags.add("rischio " + r.risk);
    }
    if (r.planObjective) {
      tags.add("OBIETTIVO DEL PIANO");
    }
    if (r.amphib) {
      tags.add("anfibio");
    }
    if (r.strafing) {
      tags.add("logoramento");
    }
    if (r.readded) {
      tags.add("ripreso");
    }
    return tags.isEmpty() ? "" : " [" + String.join(", ", tags) + "]";
  }

  private void writeObjectives(final StringBuilder sb, final GameState data) {
    final List<AttackRecord> ranked =
        attacks.values().stream()
            .filter(r -> !Double.isNaN(r.priority) && r.priority > 0)
            .sorted(Comparator.comparingDouble((AttackRecord r) -> r.priority).reversed())
            .toList();
    sb.append("  Obiettivi principali del turno (per priorita'):\n");
    if (ranked.isEmpty()) {
      sb.append("    nessun bersaglio con priorita' positiva\n");
    }
    for (int i = 0; i < Math.min(TOP_SHOWN, ranked.size()); i++) {
      final AttackRecord r = ranked.get(i);
      sb.append(
          String.format(
              Locale.ROOT,
              "    %d. %s%s: priorita' %s (quota VC %s), valore %s, quota victory city %.0f%%"
                  + " -> %s%n",
              i + 1,
              r.territory,
              owner(r),
              Italian.number(r.priority),
              Italian.number(r.priorityVictoryCity),
              Italian.number(r.value),
              r.victoryCityShare() * 100,
              statusText(r)));
    }
    final List<String> top = ranked.stream().limit(TOP_COMPARED).map(r -> r.territory).toList();
    final Map<String, Double> values = new HashMap<>();
    attacks.values().stream()
        .filter(r -> !Double.isNaN(r.priority))
        .forEach(r -> values.put(r.territory, r.priority));
    final JsonObject json = event("obiettivi");
    final JsonArray topJson = new JsonArray();
    ranked.stream()
        .limit(TOP_COMPARED)
        .forEach(
            r -> {
              final JsonObject o = new JsonObject();
              o.addProperty("territorio", r.territory);
              o.addProperty("priorita", round1(r.priority));
              o.addProperty("priorita_vc", round1(r.priorityVictoryCity));
              o.addProperty("valore", round1(r.value));
              o.addProperty("valore_vc", round1(r.valueVictoryCity));
              o.addProperty("stato", statusCode(r));
              topJson.add(o);
            });
    json.add("top", topJson);
    final Optional<GameDiary.Objectives> previous = diary.previousObjectives(playerName);
    if (previous.isPresent()) {
      final List<String> entered =
          top.stream().filter(n -> !previous.get().top().contains(n)).toList();
      final List<String> exited =
          previous.get().top().stream().filter(n -> !top.contains(n)).toList();
      sb.append(
          String.format(
              Locale.ROOT,
              "  Cambi negli obiettivi (top %d) rispetto al round %d:%n",
              TOP_COMPARED,
              previous.get().round()));
      if (entered.isEmpty() && exited.isEmpty()) {
        sb.append("    nessun cambio\n");
      }
      final JsonArray enteredJson = new JsonArray();
      for (final String n : entered) {
        final Double before = previous.get().values().get(n);
        sb.append("    + entrato ")
            .append(n)
            .append(": priorita' ")
            .append(Italian.number(values.get(n)))
            .append(
                before == null
                    ? " (il turno prima non era un bersaglio possibile)"
                    : " (prima " + Italian.number(before) + ")")
            .append('\n');
        enteredJson.add(change(n, before, values.get(n), null));
      }
      final JsonArray exitedJson = new JsonArray();
      for (final String n : exited) {
        final AttackRecord now = attacks.get(n);
        final Double before = previous.get().values().get(n);
        final String why;
        if (now == null) {
          why = whyNoLongerTarget(data, n);
        } else if (Double.isNaN(now.priority)) {
          why = "non arriva alla classifica: " + Italian.reason(now.dropReason);
        } else {
          why = "priorita' scesa a " + Italian.number(now.priority);
        }
        sb.append("    - uscito ")
            .append(n)
            .append(" (prima ")
            .append(before == null ? "?" : Italian.number(before))
            .append("): ")
            .append(why)
            .append('\n');
        exitedJson.add(
            change(
                n, before, now == null || Double.isNaN(now.priority) ? null : now.priority, why));
      }
      json.add("entrati", enteredJson);
      json.add("usciti", exitedJson);
      json.addProperty("round_precedente", previous.get().round());
    }
    diary.json(json);
    diary.setObjectives(playerName, new GameDiary.Objectives(round, top, values));
  }

  private String whyNoLongerTarget(final GameState data, final String territory) {
    final Territory t = data.getMap().getTerritoryOrNull(territory);
    final GamePlayer player = data.getPlayerList().getPlayerId(playerName);
    if (t == null || player == null) {
      return "non e' piu' un bersaglio possibile";
    }
    if (t.isWater()) {
      return t.anyUnitsMatch(Matches.enemyUnit(player))
          ? "navi nemiche fuori portata questo turno"
          : "nessuna nave nemica rimasta nella zona";
    }
    if (!Matches.isTerritoryEnemy(player).test(t)) {
      return "non piu' nemico: ora di " + Italian.nation(t.getOwner().getName());
    }
    return "fuori portata questo turno (nessuna unita' puo' attaccarlo)";
  }

  private static JsonObject change(
      final String territory,
      @Nullable final Double before,
      @Nullable final Double now,
      @Nullable final String why) {
    final JsonObject o = new JsonObject();
    o.addProperty("territorio", territory);
    if (before != null) {
      o.addProperty("priorita_prima", round1(before));
    }
    if (now != null) {
      o.addProperty("priorita_ora", round1(now));
    }
    if (why != null) {
      o.addProperty("motivo", why);
    }
    return o;
  }

  private static String statusText(final AttackRecord r) {
    if (r.isDropped()) {
      return "scartato (" + Italian.reason(r.dropReason) + ")";
    }
    if (Boolean.FALSE.equals(r.executed)) {
      return "pianificato, non eseguito";
    }
    return r.planned ? "attaccato" : "non attaccato";
  }

  private static String statusCode(final AttackRecord r) {
    if (r.isDropped()) {
      return "scartato";
    }
    if (Boolean.FALSE.equals(r.executed)) {
      return "non_eseguito";
    }
    return r.planned ? "eseguito" : "candidato";
  }

  private void writeNeutrals(final StringBuilder sb, final List<AttackRecord> all) {
    final List<AttackRecord> neutrals = sorted(all.stream().filter(r -> r.neutral));
    sb.append("  NEUTRALI:");
    if (neutrals.isEmpty() && neutralsNotConsidered.isEmpty()) {
      sb.append(" nessun neutrale tra i bersagli possibili\n");
      return;
    }
    sb.append('\n');
    for (final AttackRecord r : neutrals) {
      sb.append("    * ")
          .append(r.territory)
          .append(owner(r))
          .append(": ")
          .append(statusText(r))
          .append(", win% max ")
          .append(Italian.percent(r.maxWin))
          .append(", difensori ")
          .append(Italian.units(r.defenders))
          .append('\n');
    }
    if (!neutralsNotConsidered.isEmpty()) {
      sb.append(
              "    * confinanti con unita' ma NON considerati (non in guerra o irraggiungibili): ")
          .append(String.join(", ", neutralsNotConsidered))
          .append('\n');
      final JsonObject json = event("neutrali_non_considerati");
      final JsonArray list = new JsonArray();
      neutralsNotConsidered.forEach(list::add);
      json.add("territori", list);
      diary.json(json);
    }
  }

  private JsonObject attackJson(final AttackRecord r) {
    final JsonObject json = event("attacco");
    json.addProperty("territorio", r.territory);
    json.addProperty("proprietario", r.owner);
    json.addProperty("neutrale", r.neutral);
    json.addProperty("mare", r.water);
    json.addProperty("stato", statusCode(r));
    if (r.dropReason != null) {
      json.addProperty("motivo_codice", r.dropReason);
      json.addProperty("motivo", Italian.reason(r.dropReason));
    }
    json.addProperty("win_stimata", round1(r.win));
    json.addProperty("win_max", round1(r.maxWin));
    json.addProperty("soglia_desiderata", r.desired);
    json.addProperty("soglia_minima", r.minimum);
    json.addProperty("priorita", round1(r.priority));
    json.addProperty("priorita_vc", round1(r.priorityVictoryCity));
    json.addProperty("priorita_piano", round1(r.priorityPlan));
    if (r.front != null) {
      json.addProperty("fronte", r.front);
    }
    if (r.risk != null) {
      json.addProperty("rischio_effettivo", r.risk);
    }
    json.addProperty("obiettivo_piano", r.planObjective);
    final JsonObject value = new JsonObject();
    value.addProperty("totale", round1(r.value));
    value.addProperty("produzione", round1(r.valueProduction));
    value.addProperty("victory_city", round1(r.valueVictoryCity));
    value.addProperty("neutrale", round1(r.valueNeutral));
    json.add("valore", value);
    json.addProperty("tuv_swing_stimato", round1(r.tuvSwing));
    json.addProperty("anfibio", r.amphib);
    json.addProperty("logoramento", r.strafing);
    json.addProperty("tenibile", r.canHold);
    json.addProperty("ripreso", r.readded);
    json.add("unita_attaccanti", counts(r.attackers));
    json.add("unita_attaccanti_max", counts(r.maxAttackers));
    json.add("difensori", counts(r.defenders));
    if (r.outcome != null) {
      json.addProperty("esito_immediato", r.outcome);
    }
    if (r.worth != null) {
      json.add("controllo_finale", worthJson(r.worth));
    }
    if (r.clearedReason != null) {
      json.addProperty("tolto_da", r.clearedReason);
      json.addProperty("tuv_nemico_trasporti", round1(r.clearedEnemyTuvSwing));
      json.addProperty("valore_sbarco", round1(r.clearedAttackValue));
    }
    if (r.transportsAfterLanding != null) {
      json.addProperty("trasporti_dopo_sbarco", r.transportsAfterLanding);
    }
    return json;
  }

  private static JsonObject worthJson(final AttackRecord.WorthInfo w) {
    final JsonObject json = new JsonObject();
    json.addProperty("win", round1(w.win()));
    json.addProperty("terra_superstite", w.landUnitRemaining());
    json.addProperty("vince_troppo_di_rado", w.capturesTooRarely());
    json.addProperty("tenibile", w.canHold());
    json.addProperty("contrattacco_win", round1(w.counterWin()));
    json.addProperty("contrattacco_tuv", round1(w.counterTuv()));
    json.addProperty("tuv_battaglia", round1(w.tuvSwing()));
    json.addProperty("valore_territorio", round1(w.territoryValue()));
    json.addProperty("valore_attacco", round1(w.attackValue()));
    json.addProperty("tuv_perso_atteso", round1(w.expectedTuvCost()));
    json.addProperty("hard_scarta", w.hardDrops());
    if (w.keptBy() != null) {
      json.addProperty("tenuto_da", w.keptBy());
    }
    final AttackRecord.ProPlusInfo p = w.proPlus();
    if (p != null) {
      final JsonObject pp = new JsonObject();
      pp.addProperty("livello", p.level());
      pp.addProperty("peso_contrattacco", Math.round(p.counterWeight() * 100) / 100.0);
      pp.addProperty("tolleranza", p.tolerance());
      pp.addProperty("valore_rischio", round1(p.riskValue()));
      pp.addProperty("obiettivo", p.objectiveTarget());
      pp.addProperty("regola_obiettivo", p.planRule() ? "piano" : "vc_obiettivo_nazionale");
      pp.addProperty("win_min_obiettivo", p.objectiveMinWin());
      pp.addProperty("limite_tuv_obiettivo", p.costLimit());
      json.add("pro_plus", pp);
    }
    return json;
  }

  // ---------------------------------------------------------------- helpers

  private JsonObject event(final String type) {
    final JsonObject json = new JsonObject();
    json.addProperty("round", round);
    json.addProperty("nazione", playerName);
    json.addProperty("ai", ai.getPlayerLabel());
    json.addProperty("fase", phase);
    json.addProperty("evento", type);
    return json;
  }

  private static JsonObject counts(final Map<String, Integer> counts) {
    final JsonObject json = new JsonObject();
    counts.forEach(json::addProperty);
    return json;
  }

  @Nullable
  private static Double round1(final double d) {
    return Double.isNaN(d) || Double.isInfinite(d) ? null : Math.round(d * 10) / 10.0;
  }

  /** Factories, bases and the like: they don't fight, so the diary doesn't count them. */
  private static List<Unit> withoutInfrastructure(final Collection<Unit> units) {
    return units.stream().filter(Matches.unitIsInfrastructure().negate()).toList();
  }

  private static Map<String, Integer> countTypes(final Collection<Unit> units) {
    final Map<String, Integer> counts = new TreeMap<>();
    for (final Unit u : units) {
      counts.merge(u.getType().getName(), 1, Integer::sum);
    }
    return counts;
  }

  private static Set<String> union(final Set<String> a, final Set<String> b) {
    final Set<String> all = new LinkedHashSet<>(a);
    all.addAll(b);
    return all;
  }

  private static List<ProTerritory> sortedByName(final Collection<ProTerritory> territories) {
    return territories.stream()
        .filter(Objects::nonNull)
        .sorted(Comparator.comparing((ProTerritory p) -> p.getTerritory().getName()))
        .toList();
  }

  /**
   * Runs a diary action: never lets an error out. After the first error the diary of this AI stops
   * for the rest of the game (one warning in the AI log and, if possible, in the diary).
   */
  private void guard(final Runnable action) {
    if (broken) {
      return;
    }
    final long start = System.nanoTime();
    try {
      action.run();
    } catch (final RuntimeException | LinkageError | StackOverflowError e) {
      broken = true;
      try {
        ProLogger.warn("Diario Pro+ disattivato per errore: " + e);
        if (diary != null) {
          diary.text("  [diario interrotto per un errore interno: " + e + "]\n");
          final JsonObject json = event("errore_diario");
          json.addProperty("errore", String.valueOf(e));
          diary.json(json);
        }
      } catch (final RuntimeException | LinkageError ignored) {
        // nothing more to do: the game goes on without diary
      }
    } finally {
      diaryNanos += System.nanoTime() - start;
    }
  }

  /** For tests: whether an internal error stopped this diary. */
  boolean isBroken() {
    return broken;
  }
}
