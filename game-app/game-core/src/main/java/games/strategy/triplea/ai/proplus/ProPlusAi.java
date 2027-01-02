package games.strategy.triplea.ai.proplus;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.triplea.ai.pro.ProAi;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.logging.ProLogUi;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.proplus.diario.DiaryRecorder;
import games.strategy.triplea.ai.proplus.strategia.OrdiniTurno;
import games.strategy.triplea.ai.proplus.strategia.PianoAttivo;
import games.strategy.triplea.ai.proplus.strategia.StatoMaggiore;
import games.strategy.triplea.ai.proplus.strategia.Strategie;
import games.strategy.triplea.ai.proplus.strategia.Valutazione;
import games.strategy.triplea.delegate.remote.IAbstractPlaceDelegate;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.delegate.remote.IPurchaseDelegate;
import java.util.List;
import java.util.Locale;

/**
 * "Pro+ (AI)": the fork's own AI, built on top of {@link ProAi} ("Hard (AI)").
 *
 * <p>It plays the {@link ProAi} logic with its own numbers ({@link ProPlusTuning}): attack
 * thresholds from the alliance's risk level ({@link ProPlusSettings}) and victory cities valued.
 * Pro+ specific behavior goes here, never in the Pro classes, so that "Hard (AI)" keeps its
 * behavior. Each overridden phase writes a "[Pro+]" line to the AI log, the first one of a turn
 * also the risk level and thresholds in use.
 */
public class ProPlusAi extends ProAi {
  public static final String PLAYER_LABEL = "Pro+ (AI)";
  public static final String LOG_PREFIX = "[Pro+] ";

  /** Round of the last turn-start line, so it is written once per turn. */
  private int loggedRound = -1;

  /** Step 3d-2: the enemy transports hunted this turn (seen at the start of the turn). */
  private List<PianoAttivo.Caccia> hunt = List.of();

  private int huntRound = -1;

  public ProPlusAi(final String name, final String playerLabel) {
    // step PROVA DI VALORE: every answer of the tuning checked against Hard's (counted only)
    super(name, playerLabel, new ProData(false, ControlloTuning.wrap(new ProPlusTuning())));
    if (ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning) {
      tuning.attach(getProData());
    }
    DiaryRecorder.attach(this);
  }

  /**
   * Step DIFESA AEREA (switch caccia_intercettori): the fighters intercept a raid when it pays;
   * Hard's answer (none) with the switch off.
   */
  @Override
  public java.util.Collection<games.strategy.engine.data.Unit> selectUnitsQuery(
      final games.strategy.engine.data.Territory current,
      final java.util.Collection<games.strategy.engine.data.Unit> possible,
      final String message) {
    if (possible == null || possible.isEmpty() || current.getData() == null) {
      return super.selectUnitsQuery(current, possible, message);
    }
    // the interceptors' owner and the territory's data: no player bridge needed
    final java.util.Optional<java.util.Collection<games.strategy.engine.data.Unit>> mine =
        DifesaAerea.intercetta(
            current.getData(), possible.iterator().next().getOwner(), current, possible);
    if (mine.isPresent()) {
      return mine.get().isEmpty() ? null : mine.get();
    }
    return super.selectUnitsQuery(current, possible, message);
  }

  @Override
  protected void purchase(
      final boolean purchaseForBid,
      final int pusToSpend,
      final IPurchaseDelegate purchaseDelegate,
      final GameData data,
      final GamePlayer player) {
    attendiCopie();
    logPhase(data, player, purchaseForBid ? "bid purchase" : "purchase");
    final boolean plan = Ablazione.attivo(data, player, Ablazione.Componente.PIANO);
    if (!purchaseForBid && plan) {
      // step 3d-2: the enemy transports hunted this turn, seen before any move
      try {
        huntRound = data.getSequence().getRound();
        hunt = PianoAttivo.of(data, player).map(PianoAttivo::getCaccia).orElse(List.of());
      } catch (final RuntimeException e) {
        hunt = List.of();
        ProLogger.warn(LOG_PREFIX + "Transport hunt check failed: " + e);
      }
    }
    if (!purchaseForBid
        && plan
        && ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning) {
      try {
        initializeData();
        tuning.prepareOperationPurchases(getProData());
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "Amphibious operations purchase check failed: " + e);
      }
    }
    if (!purchaseForBid) {
      // EGITTO UK: the troops around the base before Hard's simulated turn (switch off: nothing)
      EgittoUk.prepara(data, player);
      // EGITTO LEGGERO: how many troops the threat asks for (switch off: nothing)
      if (EgittoUk.leggera(data, player)) {
        try {
          initializeData();
          prepareData(data);
          attendiCalcolatore(data, player);
          initializeData();
          EgittoUk.preparaLeggera(getProData(), getCalc());
        } catch (final RuntimeException e) {
          ProLogger.warn(LOG_PREFIX + "egitto leggero failed: " + e);
        }
      }
      // RINFORZA TESTE: the factories that can produce this turn (switch off: nothing)
      RinforzaTeste.inizioTurno(data, player);
      // SCORTA SULLA MINACCIA: what the US convoys need above the minimum (switch off: nothing)
      if (ScortaMinaccia.attiva(data, player)
          && ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning) {
        try {
          initializeData();
          prepareData(data);
          attendiCalcolatore(data, player);
          initializeData();
          MemoriaSbarchi.leggi(data, player, tuning.p6a());
          ScortaMinaccia.prepara(getProData(), getCalc(), tuning.p6a().ultimoRaduno);
        } catch (final RuntimeException e) {
          ProLogger.warn(LOG_PREFIX + "scorta minaccia failed: " + e);
        }
      }
      // SBARCO UK: the port of the transports and the escorts it needs (switch off: nothing)
      if (SbarcoUk.turno(data, player).isPresent()) {
        try {
          initializeData();
          prepareData(data);
          attendiCalcolatore(data, player);
          initializeData();
          CoperturaUk.prepara(getProData(), getCalc());
        } catch (final RuntimeException e) {
          ProLogger.warn(LOG_PREFIX + "copertura uk failed: " + e);
        }
      }
      // step PROVA DI VALORE: the joint operation's start, state and outcome (switch off: nothing)
      try {
        initializeData();
        report(data, OperazioniCongiunte.aggiorna(getProData(), getCalc()));
        // step COERENZA STIME: the units the strategist's estimates count stay out of the attacks
        // the Pro AI plans now (on a copy of the game) for its combat move
        if (Stratega.gioca(data, player)
            && ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning) {
          initializeData();
          final java.util.Set<games.strategy.engine.data.Unit> keep =
              new java.util.LinkedHashSet<>(
                  OperazioniCongiunte.trattenuteAllAcquisto(getProData(), getCalc()));
          // step C2-bis: the computed defense only in the shadow (diary); Hard defends
          try {
            initializeData();
            Tracciamento.aggiorna(data, player);
            Difesa.calcola(getProData(), getCalc(), keep);
          } catch (final RuntimeException e) {
            ProLogger.warn(LOG_PREFIX + "Shadow defense plan failed: " + e);
          }
          // step R2a: the shadow campaign planner (diary only, never an effect on the game)
          initializeData();
          CampagnaOmbra.calcola(getProData(), getCalc(), player);
          // step R2b: the first campaign that acts (switch "impegno", off by default)
          if (Impegno.attivo(data, player)) {
            // step R5: the battle calculator may still be copying the game in the background (the
            // previous nation set it): wait for the copy before the game properties are written
            if (AlleatiR5.attivo(data, player)) {
              prepareData(data);
              attendiCalcolatore(data, player);
            }
            initializeData();
            Impegno.inizioTurno(getProData(), getCalc(), player);
            // step R3a: the landing force in preparation and the wave stay out of Hard's plan
            keep.addAll(SbarcoCoordinato.trattenute(data, player));
            // step R4 (A3): the bombers for the raid on Moscow stay out of Hard's attacks
            keep.addAll(Assedio.trattenute(data, player));
            // step P13: every bomber that reaches the raid's target (lever "bombardamento_mosca")
            if (BombardamentoMosca.attivo(data, player)) {
              initializeData();
              keep.addAll(BombardamentoMosca.trattenute(getProData()));
            }
            // step R6c: the Italian convoy stays out of Hard's attacks
            keep.addAll(ConvoglioItalia.trattenute(data, player));
          }
          // step P1: the task (switch "compiti", replaces the commitment of the alliance)
          if (Compiti.attivo(data, player)) {
            prepareData(data);
            attendiCalcolatore(data, player);
            initializeData();
            Compiti.inizioTurno(getProData(), getCalc(), player);
            keep.addAll(Compiti.trattenute(data, player));
          }
          if (!keep.isEmpty()) {
            tuning.holdCombatForPurchase(data, player, keep);
          }
        }
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "Joint operation update failed: " + e);
      }
    }
    // step P5: the two levers (switches off: nothing)
    if (!purchaseForBid) {
      startLevers(data, player);
      // step P12: Italy's balance (switches off: nothing)
      startItaly(data, player);
    }
    // step P16 (A): Germany's fast purchase needs the calculator at the end of the purchase
    if (!purchaseForBid
        && GermaniaVeloce.attivo(data, player)
        && ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning p16tuning) {
      p16tuning.p16().pulisci();
      p16tuning.p16().calc = getCalc();
      p16tuning.p16().inizio(data, player);
    }
    // step P4: the three indications (switches off: nothing, Hard's own purchase)
    final java.util.Optional<GuerraVicina.Vista> view =
        purchaseForBid ? java.util.Optional.empty() : startIndications(data, player);
    if (view.isPresent()
        && ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning p4tuning) {
      purchaseInWarView(pusToSpend, purchaseDelegate, data, player, view.get(), p4tuning);
    } else if (!purchaseForBid
        && GuerraVicina.soloValoreMare(data, player)
        && ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning p4tuning) {
      // step P4 (A): the first war turns, only the sea zones' value
      p4tuning.p4().soloValoreMare = true;
      try {
        super.purchase(purchaseForBid, pusToSpend, purchaseDelegate, data, player);
      } finally {
        p4tuning.p4().soloValoreMare = false;
      }
      try {
        if (IndicazioniP4.attivo(data, player, StrategaInterruttori.USA_PRONTI)) {
          GuerraVicina.registraValoreMare(data, player, p4tuning.p4());
        }
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "P4 register failed: " + e);
      }
    } else {
      super.purchase(purchaseForBid, pusToSpend, purchaseDelegate, data, player);
    }
    if (!purchaseForBid
        && ForzaSbarco.attivo(data, player)
        && ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning p5tuning) {
      try {
        ForzaSbarco.registraAcquisto(data, player, p5tuning.p5a());
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "P5 register failed: " + e);
      }
    }
    // step P16 (A): the row of Germany's fast purchase, on the real game
    if (!purchaseForBid
        && ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning p16tuning) {
      GermaniaVeloce.registra(data, player, p16tuning.p16());
    }
    // step P7 (C): the row of the UK's indication, on the real game
    if (!purchaseForBid) {
      IndicazioniP7.registraPronti(data, player);
      // step PV1 (A, B): the rows of the cargo and of the capital
      registerPv1Purchase(data, player);
      // step ALLEATI FORTI: the bombers bought (switch off: nothing)
      BombardamentoGermania.registraAcquisto(data, player);
      // step DIFESA AEREA: the fighters ordered (switch off: nothing)
      DifesaAerea.registraAcquisto(data, player);
      // step CATENA DI SBARCHI: the orders sized on the transports (switch off: nothing)
      CatenaSbarchi.registraAcquisto(data, player);
      // step PRESSIONE A OVEST: the US transports bought or stopped (switch off: nothing)
      PressioneOvest.registraAcquisto(data, player);
    }
    // step P12: the balance's row, on the real game
    if (!purchaseForBid
        && LeveItalia.alcuna(data, player)
        && ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning p12tuning) {
      LeveItalia.registraAcquisto(data, player, p12tuning.p12());
    }
    if (!purchaseForBid && Stratega.gioca(data, player)) {
      try {
        Difesa.registraBudget(data, player);
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "Budget record failed: " + e);
      }
    }
    saveCheck(data, player);
  }

  @Override
  protected void move(
      final boolean nonCombat,
      final IMoveDelegate moveDel,
      final GameData data,
      final GamePlayer player) {
    attendiCopie();
    logPhase(data, player, nonCombat ? "non-combat move" : "combat move");
    if (nonCombat) {
      landOnCarriers(moveDel, data, player);
      playAmphibiousOperations(moveDel, data, player);
    }
    playJointOperation(nonCombat, moveDel, data, player);
    if (nonCombat) {
      playCommitment(moveDel, data, player);
      playTask(true, moveDel, data, player);
    } else {
      playCoordinatedLanding(moveDel, data, player);
      playTask(false, moveDel, data, player);
      playConcentratedLanding(moveDel, data, player);
      playItalyLanding(moveDel, data, player);
      playTaranto(moveDel, data, player);
      reserveBeachPlanes(data, player);
    }
    if (nonCombat) {
      playLevers(moveDel, data, player);
    }
    final java.util.Set<games.strategy.engine.data.Unit> escorts =
        nonCombat ? reserveUnloadEscorts(data, player) : java.util.Set.of();
    super.move(nonCombat, moveDel, data, player);
    if (!escorts.isEmpty()) {
      playUnloadEscorts(moveDel, data, player, escorts);
    }
    if (nonCombat) {
      playPv1AfterHard(moveDel, data, player);
      playAmericanEscorts(moveDel, data, player);
    } else {
      playUkraineCounterattack(moveDel, data, player);
      playFortressCounterattack(moveDel, data, player);
      playCloseRoad(moveDel, data, player);
    }
    if (!nonCombat
        && AereiCorretti.attivo(data, player)
        && ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning) {
      AereiCorretti.registraCombattimento(tuning.p14(), data, player);
    }
    if (nonCombat) {
      registerCityAndBridgehead(data, player);
      registerIndications(data, player);
    }
    saveCheck(data, player);
  }

  /**
   * Step P14: before any other non-combat move, the air units of Pro+'s carrier landings fly to
   * their carrier; Hard leaves them and the carriers there. Nothing with the switch off.
   */
  private void landOnCarriers(
      final IMoveDelegate moveDel, final GameData data, final GamePlayer player) {
    if (!AereiCorretti.attivo(data, player)
        || !(ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning)) {
      return;
    }
    try {
      tuning.holdLandings(data, player, AereiCorretti.atterra(tuning.p14(), data, player, moveDel));
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "P14 carrier landings failed: " + e);
    }
  }

  /**
   * Step PROVA DI VALORE: the hand-written joint operation moves first (steps in the combat move,
   * reserves and completion in the non-combat move); the Pro AI then leaves its units where they
   * are. Nothing with the operation's switch off.
   */
  private void playJointOperation(
      final boolean nonCombat,
      final IMoveDelegate moveDel,
      final GameData data,
      final GamePlayer player) {
    if (!(ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning)) {
      return;
    }
    final List<OperazioneCongiunta.Definizione> defs = OperazioneCongiunta.tutte(data, player);
    if (defs.isEmpty()) {
      return;
    }
    try {
      // one operation after the other (step STRATEGA LLM: several at once), each on the board
      // left by the earlier ones and without their units
      OperazioniCongiunte.Esito result = OperazioniCongiunte.Esito.NESSUNO;
      for (final OperazioneCongiunta.Definizione d : defs) {
        try {
          initializeData();
          prepareData(data);
          if (OperazioneCongiunta.isStratega(d.id())) {
            attendiCalcolatore(data, player);
          }
          final OperazioniCongiunte.Esito one =
              nonCombat
                  ? OperazioniCongiunte.nonCombattimento(
                      getProData(), getCalc(), moveDel, d, result.tenute())
                  : OperazioniCongiunte.combattimento(
                      getProData(), getCalc(), moveDel, d, result.tenute());
          result = OperazioniCongiunte.unisci(result, one);
        } catch (final RuntimeException e) {
          ProLogger.warn(LOG_PREFIX + "Joint operation " + d.id() + " failed: " + e);
        }
      }
      if (nonCombat) {
        tuning.holdForOperation(data, player, result.tenute());
      } else if (Stratega.gioca(data, player)) {
        // step R1 (A1): Hard planned its combat move at the purchase (on a copy), so a target
        // forced now or units held now that the plan did not exclude would be ignored: the units
        // held at the purchase stay held, and Hard plans again on the real board
        initializeData();
        final java.util.Set<games.strategy.engine.data.Unit> before =
            new java.util.LinkedHashSet<>(tuning.combatHeldUnits(getProData()));
        before.removeIf(u -> !u.isOwnedBy(player) || !data.getUnits().getUnits().contains(u));
        final java.util.Set<games.strategy.engine.data.Unit> keep =
            new java.util.LinkedHashSet<>(before);
        keep.addAll(result.tenute());
        tuning.holdCombat(data, player, keep);
        final boolean forced = OperazioniCongiunte.forzaUnBersaglio(getProData());
        if (hasStoredCombatMove() && (forced || !before.containsAll(result.tenute()))) {
          forgetStoredCombatMove();
          ProPlusSettings.allianceOf(data, player)
              .ifPresent(
                  a ->
                      Stratega.contaBlocco(
                          data.getProperties(),
                          a,
                          Stratega.BLOCCO_RIPIANIFICA,
                          player.getName()
                              + (forced ? ": bersaglio forzato" : ": unita' trattenute")));
          final List<String> lines = new java.util.ArrayList<>(result.righe());
          lines.add(
              "Stratega: piano d'attacco di Hard ricalcolato dopo le operazioni ("
                  + (forced ? "bersaglio forzato" : "unita' trattenute non escluse all'acquisto")
                  + ")");
          result =
              new OperazioniCongiunte.Esito(result.tenute(), List.copyOf(lines), result.eventi());
        }
      } else {
        tuning.holdCombat(data, player, result.tenute());
      }
      report(data, result);
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "Joint operation failed: " + e);
    }
  }

  /**
   * Step R2b: the commitment's non-combat move (cover of the stages taken, routing toward the
   * gathering territory) before Hard's; Hard leaves those units where they are. Never in the combat
   * move: there Hard keeps every unit. Nothing with the switch off.
   */
  private void playCommitment(
      final IMoveDelegate moveDel, final GameData data, final GamePlayer player) {
    if (!Impegno.attivo(data, player)
        || !(ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning)) {
      return;
    }
    try {
      initializeData();
      prepareData(data);
      attendiCalcolatore(data, player);
      final java.util.Set<games.strategy.engine.data.Unit> held =
          Impegno.nonCombattimento(getProData(), getCalc(), moveDel, player);
      if (!held.isEmpty()) {
        tuning.holdForOperation(data, player, held);
      }
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "Commitment non-combat move failed: " + e);
    }
  }

  /**
   * Step P4, at the start of the purchase: the turn's state, the watched targets (B), the
   * counterattack targets (C2) and the first war turn's row (A). The war view of A, if any.
   */
  private java.util.Optional<GuerraVicina.Vista> startIndications(
      final GameData data, final GamePlayer player) {
    final boolean a = IndicazioniP4.attivo(data, player, StrategaInterruttori.USA_PRONTI);
    final boolean b = IndicazioniP4.attivo(data, player, StrategaInterruttori.NORVEGIA_PRESTO);
    final boolean c = FronteCasa.attivo(data, player);
    if (!(a || b || c)
        || !(ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning)) {
      return java.util.Optional.empty();
    }
    final IndicazioniP4.Stato st = tuning.p4();
    final int round = data.getSequence().getRound();
    st.inizio(round);
    IndicazioniP4.tap(getProData(), st);
    try {
      if (b) {
        IndicazioniP4.bersagliDelRound(player.getName(), round)
            .forEach(x -> st.osservatiB.add(x.territorio()));
      }
      if (c) {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        FronteCasa.inizioTurno(getProData(), getCalc(), st);
      }
      if (a) {
        GuerraVicina.registraPrimoTurno(data, player);
        return GuerraVicina.vista(data, player);
      }
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "P4 start failed: " + e);
    }
    return java.util.Optional.empty();
  }

  /**
   * Step P4 (A): Hard's purchase planned on the copy with the relationships of the war to come; the
   * purchase goes to the real delegate, the moves planned on the copy are forgotten.
   */
  private void purchaseInWarView(
      final int pusToSpend,
      final IPurchaseDelegate purchaseDelegate,
      final GameData data,
      final GamePlayer player,
      final GuerraVicina.Vista view,
      final ProPlusTuning tuning) {
    final IndicazioniP4.Stato st = tuning.p4();
    st.vista = view;
    try {
      // the diary's turn is opened on the real game (the copy would open a new diary)
      getProData().getRecorder().phaseStart(data, player, "purchase");
      super.purchase(
          false,
          pusToSpend,
          GuerraVicina.delegato(purchaseDelegate, data, player),
          view.data(),
          view.player());
    } finally {
      st.vista = null;
      forgetStoredCombatMove();
      forgetStoredFactoryMove();
    }
    try {
      GuerraVicina.registraAcquisto(data, player, st, view.guerra());
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "P4 register failed: " + e);
    }
  }

  /**
   * Step P12, at the start of Italy's purchase: the capital's shortfall, the sea task and the
   * orders of the balance. Nothing with the switches off.
   */
  private void startItaly(final GameData data, final GamePlayer player) {
    if (!LeveItalia.alcuna(data, player)
        || !(ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning)) {
      return;
    }
    try {
      initializeData();
      prepareData(data);
      attendiCalcolatore(data, player);
      initializeData();
      LeveItalia.inizioAcquisto(getProData(), getCalc(), tuning.p12());
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "P12 start failed: " + e);
      tuning.p12().pulisci();
    }
  }

  /**
   * Step P12 (C, E): the loaded Italian transports next to the sea task's land land there before
   * Hard's combat move; Hard then plans again without them. Nothing with the switches off.
   */
  private void playItalyLanding(
      final IMoveDelegate moveDel, final GameData data, final GamePlayer player) {
    if (!LeveItalia.mare(data, player)
        || !(ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning)) {
      return;
    }
    try {
      initializeData();
      prepareData(data);
      attendiCalcolatore(data, player);
      initializeData();
      final java.util.Set<games.strategy.engine.data.Unit> moved =
          LeveItalia.combattimento(getProData(), getCalc(), moveDel);
      if (moved.isEmpty()) {
        return;
      }
      initializeData();
      final java.util.Set<games.strategy.engine.data.Unit> keep =
          new java.util.LinkedHashSet<>(tuning.combatHeldUnits(getProData()));
      keep.removeIf(u -> !u.isOwnedBy(player) || !data.getUnits().getUnits().contains(u));
      keep.addAll(moved);
      tuning.holdCombat(data, player, keep);
      if (hasStoredCombatMove()) {
        forgetStoredCombatMove();
      }
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "P12 landing failed: " + e);
    }
  }

  /**
   * Step P13 (taranto): the UK's raid on the Italian fleet at round 1 before Hard's combat move;
   * Hard then plans again without the units sent. Nothing with the switch off.
   */
  private void playTaranto(
      final IMoveDelegate moveDel, final GameData data, final GamePlayer player) {
    if (!Taranto.attivo(data, player)
        || !(ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning)) {
      return;
    }
    try {
      initializeData();
      prepareData(data);
      attendiCalcolatore(data, player);
      initializeData();
      final java.util.Set<games.strategy.engine.data.Unit> moved =
          Taranto.combattimento(getProData(), getCalc(), moveDel);
      if (moved.isEmpty()) {
        return;
      }
      initializeData();
      final java.util.Set<games.strategy.engine.data.Unit> keep =
          new java.util.LinkedHashSet<>(tuning.combatHeldUnits(getProData()));
      keep.removeIf(u -> !u.isOwnedBy(player) || !data.getUnits().getUnits().contains(u));
      keep.addAll(moved);
      tuning.holdCombat(data, player, keep);
      if (hasStoredCombatMove()) {
        forgetStoredCombatMove();
      }
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "P13 Taranto failed: " + e);
    }
  }

  /**
   * Step P5, at the start of the purchase: B's losses of last turn's escort and a new turn; A's
   * plan of the three steps (orders for Hard's purchase). Nothing with the switches off.
   */
  private void startLevers(final GameData data, final GamePlayer player) {
    if (!(ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning)) {
      return;
    }
    try {
      if (ScortaSbarco.attivo(data, player)) {
        ScortaSbarco.inizioTurno(data, player, tuning.p5b());
      }
      // step P6 (A): last round's landings after the enemy's turn
      if (SbarcoConcentrato.attivo(data, player)) {
        MemoriaSbarchi.leggi(data, player, tuning.p6a());
        SbarcoConcentrato.inizioTurno(data, player, tuning.p6a());
      }
      // step CATENA DI SBARCHI: last round's attempts and the sector of the round (real board)
      if (CatenaSbarchi.attiva(data, player)) {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        CatenaSbarchi.inizioTurno(getProData(), getCalc());
      }
      // step P7 (B): the ally's landings of this round (the weight acts on Hard's copy too)
      if (IndicazioniP7.attivo(data, player, StrategaInterruttori.PONTE_UK)) {
        IndicazioniP7.inizioTurno(data, player, tuning.p7b());
      }
      final java.util.Optional<ForzaSbarco.Fase> phase = ForzaSbarco.fase(data, player);
      if (phase.isPresent()) {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        ForzaSbarco.piano(getProData(), getCalc(), tuning.p5a(), phase.get());
      } else {
        tuning.p5a().pulisci();
      }
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "P5 start failed: " + e);
      tuning.p5a().pulisci();
    }
    // step PV1 (A): the cargo of the empty transports at the port (switch "usa_carico")
    try {
      if (UsaCarico.attivo(data, player)) {
        initializeData();
        UsaCarico.piano(getProData(), tuning.pv1a());
      } else {
        tuning.pv1a().pulisci();
      }
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "PV1 cargo failed: " + e);
      tuning.pv1a().pulisci();
    }
    // step PV1 (B): the threat on the capital and its defense (switch "capitale_oltranza")
    try {
      if (CapitaleOltranza.attivo(data, player)) {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        CapitaleOltranza.piano(getProData(), getCalc(), tuning.pv1b());
      } else {
        tuning.pv1b().pulisci();
      }
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "PV1 capital failed: " + e);
      tuning.pv1b().pulisci();
    }
  }

  /** Step PV1 (A, B): the rows of the purchase, on the real game. */
  private void registerPv1Purchase(final GameData data, final GamePlayer player) {
    if (!(ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning)) {
      return;
    }
    try {
      if (UsaCarico.attivo(data, player)) {
        UsaCarico.registraAcquisto(data, player, tuning.pv1a());
      }
      if (CapitaleOltranza.attivo(data, player)) {
        CapitaleOltranza.registraAcquisto(data, player, tuning.pv1b());
      }
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "PV1 register failed: " + e);
    }
  }

  /**
   * Step PV1, the non-combat move before Hard's: the Russian capital held (B1, B2), the British
   * units in America (C1 unload and load on US transports, C2 wait at the port). Returns the units
   * Hard must leave where they are.
   */
  private java.util.Set<games.strategy.engine.data.Unit> playPv1(
      final IMoveDelegate moveDel, final GameData data, final GamePlayer player) {
    final java.util.Set<games.strategy.engine.data.Unit> held = new java.util.LinkedHashSet<>();
    if (!(ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning)) {
      return held;
    }
    if (CapitaleOltranza.attivo(data, player)) {
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        held.addAll(
            CapitaleOltranza.nonCombattimento(getProData(), getCalc(), moveDel, tuning.pv1b()));
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "PV1 capital non-combat failed: " + e);
      }
    }
    if (PonteAlleato.attivo(data, player) && PonteAlleato.britannico(player)) {
      try {
        final int unloaded = PonteAlleato.scarica(data, player, moveDel).size();
        final int loaded = PonteAlleato.carica(data, player, moveDel).size();
        final java.util.Set<games.strategy.engine.data.Unit> port =
            PonteAlleato.alPorto(data, player, moveDel);
        held.addAll(port);
        PonteAlleato.registraTurno(data, player, loaded, unloaded, port.size());
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "PV1 bridge failed: " + e);
      }
    }
    return held;
  }

  /**
   * Step P15 (A, ucraina_contrattacco): after Hard's combat move, Russia's extra attacks on
   * Ukraine, Novgorod and the Axis territories next to Ukraine. Nothing with the switch off.
   */
  private void playUkraineCounterattack(
      final IMoveDelegate moveDel, final GameData data, final GamePlayer player) {
    if (!UcrainaContrattacco.attivo(data, player)) {
      return;
    }
    try {
      initializeData();
      prepareData(data);
      attendiCalcolatore(data, player);
      initializeData();
      UcrainaContrattacco.combattimento(getProData(), getCalc(), moveDel);
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "P15 counterattack failed: " + e);
    }
  }

  /**
   * Step ALLEATI FORTI (leningrado_fortezza): after Hard's combat move, Russia's extra attacks on
   * the isolated Axis stacks. Nothing with the switch off.
   */
  private void playFortressCounterattack(
      final IMoveDelegate moveDel, final GameData data, final GamePlayer player) {
    if (!LeningradoFortezza.attivo(data, player)) {
      return;
    }
    try {
      initializeData();
      prepareData(data);
      attendiCalcolatore(data, player);
      initializeData();
      LeningradoFortezza.contrattacco(getProData(), getCalc(), moveDel);
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "Alleati forti, counterattack failed: " + e);
    }
  }

  /** CHIUDI STRADA: after Hard's combat move, the roads to the capital closed for a turn. */
  private void playCloseRoad(
      final IMoveDelegate moveDel, final GameData data, final GamePlayer player) {
    if (!ChiudiStrada.attiva(data, player)) {
      return;
    }
    try {
      initializeData();
      prepareData(data);
      attendiCalcolatore(data, player);
      initializeData();
      ChiudiStrada.combattimento(getProData(), getCalc(), moveDel, this::getUnitsToPlace);
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "chiudi strada failed: " + e);
    }
  }

  /**
   * Step P15, the non-combat move before Hard's: the real outcome of A's attacks; B's
   * reinforcements of Ukraine (Hard leaves them there). Nothing with the switches off.
   */
  private java.util.Set<games.strategy.engine.data.Unit> playUkraine(
      final IMoveDelegate moveDel, final GameData data, final GamePlayer player) {
    final java.util.Set<games.strategy.engine.data.Unit> held = new java.util.LinkedHashSet<>();
    if (UcrainaContrattacco.attivo(data, player)) {
      UcrainaContrattacco.esiti(data, player);
    }
    if (ChiudiStrada.attiva(data, player)) {
      ChiudiStrada.esiti(data, player);
    }
    if (RientroNord.attiva(data, player)) {
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        held.addAll(RientroNord.nonCombattimento(getProData(), getCalc(), moveDel));
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "rientro nord failed: " + e);
      }
    }
    if (Leningrado.attiva(data, player)) {
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        held.addAll(Leningrado.nonCombattimento(getProData(), getCalc(), moveDel));
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "leningrado failed: " + e);
      }
    }
    if (UcrainaPresidio.attivo(data, player)) {
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        held.addAll(UcrainaPresidio.nonCombattimento(getProData(), getCalc(), moveDel));
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "P15 garrison failed: " + e);
      }
    }
    return held;
  }

  /** SCORTA SCARICO USA: after every other move (switch off: nothing). */
  private void playAmericanEscorts(
      final IMoveDelegate moveDel, final GameData data, final GamePlayer player) {
    if (!ScortaScarico.ancheVuoti(data, player)) {
      return;
    }
    try {
      initializeData();
      prepareData(data);
      attendiCalcolatore(data, player);
      initializeData();
      ScortaScarico.ridistribuisci(getProData(), getCalc(), moveDel);
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "scorta scarico usa failed: " + e);
    }
  }

  /** SCORTA SCARICO: the free British warships that wait for the end of Hard's move. */
  private java.util.Set<games.strategy.engine.data.Unit> reserveUnloadEscorts(
      final GameData data, final GamePlayer player) {
    if (!ScortaScarico.attiva(data, player)
        || ScortaScarico.ancheVuoti(data, player)
        || !(ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning)) {
      return java.util.Set.of();
    }
    try {
      initializeData();
      prepareData(data);
      attendiCalcolatore(data, player);
      initializeData();
      final var ships = ScortaScarico.riserva(getProData(), tuning.heldUnits(getProData()));
      if (!ships.isEmpty()) {
        tuning.holdForOperation(data, player, ships);
      }
      return ships;
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "scorta scarico, reserve failed: " + e);
      return java.util.Set.of();
    }
  }

  /** SCORTA SCARICO: the reserve covers the transports, then Hard moves the ships left alone. */
  private void playUnloadEscorts(
      final IMoveDelegate moveDel,
      final GameData data,
      final GamePlayer player,
      final java.util.Set<games.strategy.engine.data.Unit> ships) {
    if (!(ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning)) {
      return;
    }
    java.util.Set<games.strategy.engine.data.Unit> back = ships;
    try {
      initializeData();
      prepareData(data);
      attendiCalcolatore(data, player);
      initializeData();
      back = ScortaScarico.copri(getProData(), getCalc(), moveDel, ships);
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "scorta scarico failed: " + e);
    }
    if (!back.isEmpty()) {
      final java.util.Set<games.strategy.engine.data.Unit> still = new java.util.LinkedHashSet<>();
      for (final var t : data.getMap().getTerritories()) {
        still.addAll(t.getMatches(games.strategy.triplea.delegate.Matches.unitIsOwnedBy(player)));
      }
      still.removeAll(back);
      tuning.hold(data, player, still);
      super.move(true, moveDel, data, player);
    }
  }

  /** Step PV1, after Hard's non-combat move: the US transports with British cargo sail (C1). */
  private void playPv1AfterHard(
      final IMoveDelegate moveDel, final GameData data, final GamePlayer player) {
    if (PonteAlleato.attivo(data, player) && !PonteAlleato.britannico(player)) {
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        PonteAlleato.naviga(getProData(), getCalc(), moveDel);
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "PV1 sail failed: " + e);
      }
    }
    if (UsaCarico.attivo(data, player)) {
      try {
        initializeData();
        UsaCarico.fineTurno(getProData());
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "PV1 end of turn failed: " + e);
      }
    }
  }

  /**
   * Step P5, the non-combat move before Hard's: A loads the troops at home in the last neutral
   * turn, B moves the escort of the landings made; Hard leaves those units where they are.
   */
  private void playLevers(
      final IMoveDelegate moveDel, final GameData data, final GamePlayer player) {
    if (!(ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning)) {
      return;
    }
    final java.util.Set<games.strategy.engine.data.Unit> held = new java.util.LinkedHashSet<>();
    // step CATENA (catena 2): the units booked by an ally go to their node first (also the
    // reinforcements booked by presidio_alleato)
    if (CatenaSbarchi.prenotazioniAttive(data, player)) {
      try {
        initializeData();
        prepareData(data);
        initializeData();
        held.addAll(CatenaSbarchi.eseguiPrenotazioni(getProData(), moveDel));
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "chain bookings failed: " + e);
      }
    }
    // step PV1 (B, C): the Russian capital, the British troops in America (switches off: nothing)
    held.addAll(playPv1(moveDel, data, player));
    // step P15: A's outcomes, B's reinforcements of Ukraine (switches off: nothing)
    held.addAll(playUkraine(moveDel, data, player));
    try {
      if (ForzaSbarco.fase(data, player).orElse(null) == ForzaSbarco.Fase.ULTIMO_NEUTRALE) {
        held.addAll(ForzaSbarco.carica(data, player, moveDel));
      }
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "P5 load failed: " + e);
    }
    try {
      if (ScortaSbarco.attivo(data, player)) {
        held.addAll(ScortaSbarco.nonCombattimento(data, player, moveDel, tuning.p5b()));
      }
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "P5 escort failed: " + e);
    }
    ForzaStabile.scriviAcquisto(data, player);
    QuotaOvestUk.scriviAcquisto(data, player);
    // EGITTO UK: the garrison of the base stays (switch off: nothing)
    EgittoUk.scriviAcquisto(data, player);
    held.addAll(EgittoUk.ferme(data, player));
    // FRONTE RUSSO: the landed force goes on toward the eastern ally (switch off: nothing)
    if (FronteRusso.attiva(data, player)) {
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        held.addAll(FronteRusso.nonCombattimento(getProData(), getCalc(), moveDel, tuning.p6a()));
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "fronte russo failed: " + e);
      }
    }
    // SBARCO COMUNE: the UK's troops and ships join the USA's landing first (switch off: nothing)
    if (SbarcoComune.inglese(data, player)) {
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        held.addAll(SbarcoComune.nonCombattimento(getProData(), getCalc(), moveDel, tuning.p6a()));
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "sbarco comune failed: " + e);
      }
    }
    // SPIAGGIA COMUNE: what waits for the joint landing stays at home (switches off: nothing)
    if (SpiaggiaComune.preparaInglesi(data, player)) {
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        held.addAll(SpiaggiaComune.tenute(getProData(), getCalc(), tuning.p6a(), moveDel));
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "spiaggia comune failed: " + e);
      }
    }
    // AVANZATA IN MASSA: the troops left behind join the force that has advanced (switch off:
    // nothing)
    if (AvanzataMassa.attiva(data, player)) {
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        held.addAll(AvanzataMassa.nonCombattimento(getProData(), getCalc(), moveDel, tuning.p6a()));
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "avanzata in massa failed: " + e);
      }
    }
    // TIENI TESTA: the bridgeheads are fed and their garrisons stay (switch off: nothing)
    if (TieniTesta.attiva(data, player)) {
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        held.addAll(TieniTesta.nonCombattimento(getProData(), getCalc(), moveDel, tuning.p6a()));
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "tieni testa failed: " + e);
      }
    }
    // step P6 (A): the landings' outcome and escort, the force on board gathers
    if (SbarcoConcentrato.attivo(data, player)) {
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        held.addAll(
            SbarcoConcentrato.nonCombattimento(getProData(), getCalc(), moveDel, tuning.p6a()));
        MemoriaSbarchi.scrivi(data, player, tuning.p6a());
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "P6 non-combat failed: " + e);
      }
    }
    // step PRESIDIO ALLEATO: the free troops on board land on a threatened allied base of value
    // that then holds (after the attack landings); presidio_ombra writes only. Switches off:
    // nothing
    if (PresidioAlleato.attivo(data, player)) {
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        final java.util.Set<games.strategy.engine.data.Unit> before =
            new java.util.LinkedHashSet<>(held);
        before.addAll(tuning.heldUnits(getProData()));
        held.addAll(PresidioAlleato.nonCombattimento(getProData(), getCalc(), moveDel, before));
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "presidio alleato failed: " + e);
      }
    }
    // step P7 (B): the UK reinforces the ally's bridgehead of the round (after Hard's combat)
    if (IndicazioniP7.attivo(data, player, StrategaInterruttori.PONTE_UK)) {
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        PonteRegnoUnito.nonCombattimento(getProData(), getCalc(), moveDel);
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "P7 bridgehead failed: " + e);
      }
    }
    // step P9+P10: the UK's whole cargo on ONE bridgehead of the round (replaces ponte_uk)
    if (PonteConcentrato.attivo(data, player) && !SbarcoComune.inglese(data, player)) {
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        PonteConcentrato.nonCombattimento(getProData(), getCalc(), moveDel);
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "P9 bridgehead failed: " + e);
      }
    }
    // step FRONTE COMUNE: the British ships cover the loaded US convoys (switch off: nothing)
    if (FronteComune.attivo(data, player)) {
      FronteComune.scriviPendenti(data, player);
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        final java.util.Set<games.strategy.engine.data.Unit> before =
            new java.util.LinkedHashSet<>(held);
        before.addAll(tuning.heldUnits(getProData()));
        held.addAll(FronteComune.scortaConvogli(getProData(), getCalc(), moveDel, before));
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "fronte comune failed: " + e);
      }
    }
    // step P12: Italy's capital, sea task and east; the German units in Italy for its capital
    if (LeveItalia.alcuna(data, player)) {
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        held.addAll(LeveItalia.nonCombattimento(getProData(), getCalc(), moveDel));
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "P12 non-combat failed: " + e);
      }
    } else if (LeveItalia.tedeschiPerRoma(data, player)) {
      held.addAll(LeveItalia.tedeschi(data, player, moveDel));
    }
    // step SPOLA: without sbarco_concentrato (Italy) the empty transports go back toward the
    // nearest port that fills them; Hard loads them there. Switch off: nothing
    if (Spola.attiva(data, player) && !SbarcoConcentrato.attivo(data, player)) {
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        final java.util.Set<games.strategy.engine.data.Unit> before =
            new java.util.LinkedHashSet<>(held);
        before.addAll(tuning.heldUnits(getProData()));
        Spola.esegui(getProData(), getCalc(), moveDel, before, false);
        before.removeAll(tuning.heldUnits(getProData()));
        held.addAll(before);
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "spola failed: " + e);
      }
    }
    // step P13: the raid's planes land at the air base (taranto); the outcome of the bombing and
    // the garrisons of the captured factories (Germany)
    if (Taranto.attivo(data, player)) {
      held.addAll(Taranto.nonCombattimento(data, player, moveDel));
    }
    if (BombardamentoMosca.attivo(data, player)) {
      BombardamentoMosca.esito(data, player);
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        held.addAll(BombardamentoMosca.basi(getProData(), getCalc(), moveDel));
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "P13 bomber bases failed: " + e);
      }
    }
    if (FabbricheTenute.attivo(data, player)) {
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        final java.util.Set<games.strategy.engine.data.Unit> before =
            new java.util.LinkedHashSet<>(held);
        before.addAll(tuning.heldUnits(getProData()));
        held.addAll(FabbricheTenute.nonCombattimento(getProData(), getCalc(), moveDel, before));
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "P13 factories failed: " + e);
      }
    }
    // step ALLEATI FORTI: the outcome of the raids and the bombers' bases (USA, UK); the gathering
    // at the fortress (Russia). Switches off: nothing
    if (BombardamentoGermania.attivo(data, player)) {
      BombardamentoGermania.esito(data, player);
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        held.addAll(BombardamentoGermania.basi(getProData(), getCalc(), moveDel));
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "Alleati forti, bomber bases failed: " + e);
      }
    }
    if (LeningradoFortezza.attivo(data, player)) {
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        held.addAll(LeningradoFortezza.raccolta(getProData(), getCalc(), moveDel));
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "Alleati forti, fortress failed: " + e);
      }
    }
    // AEREI SULLA SPIAGGIA: the planes land on the beachheads that hold with them, after the troops
    // (switch off: nothing)
    final java.util.Set<games.strategy.engine.data.Unit> beach = new java.util.LinkedHashSet<>();
    if (AereiSpiaggia.attiva(data, player)) {
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        beach.addAll(AereiSpiaggia.nonCombattimento(getProData(), getCalc(), moveDel));
        held.addAll(beach);
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "aerei spiaggia failed: " + e);
      }
    }
    // SCORTA BOMBARDIERI: the free fighters land where they can escort. Switch off: nothing
    if (ScortaBombardieri.attiva(data, player)) {
      try {
        initializeData();
        prepareData(data);
        attendiCalcolatore(data, player);
        initializeData();
        held.addAll(
            ScortaBombardieri.basi(
                getProData(), getCalc(), moveDel, java.util.Set.copyOf(held), beach));
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "scorta bombardieri failed: " + e);
      }
    }
    // step DIFESA AEREA: the interceptors at the threatened factories. Switch off: nothing
    if (DifesaAerea.caccia(data, player)) {
      try {
        initializeData();
        prepareData(data);
        initializeData();
        held.addAll(DifesaAerea.posiziona(getProData(), moveDel, beach));
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "Difesa aerea, fighters failed: " + e);
      }
    }
    if (!held.isEmpty()) {
      tuning.holdForOperation(data, player, held);
    }
  }

  /** Step P4: the rows of B and C after Hard's non-combat move (the battles are over). */
  private void registerIndications(final GameData data, final GamePlayer player) {
    if (!(ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning)) {
      return;
    }
    try {
      if (IndicazioniP4.attivo(data, player, StrategaInterruttori.NORVEGIA_PRESTO)) {
        IndicazioniP4.registraBersagli(data, player, tuning.p4());
      }
      if (FronteCasa.attivo(data, player)) {
        FronteCasa.registra(data, player, tuning.p4());
      }
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "P4 register failed: " + e);
    }
  }

  /**
   * Step P3: after Hard's non-combat move, the register of the bridgehead weight and of the city
   * (rows only, no move). Nothing with the switch off.
   */
  private void registerCityAndBridgehead(final GameData data, final GamePlayer player) {
    if (!CittaPonte.attivo(data, player)) {
      return;
    }
    try {
      initializeData();
      prepareData(data);
      attendiCalcolatore(data, player);
      CittaPonte.dopoNonCombattimento(getProData(), getCalc(), player);
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "P3 register failed: " + e);
    }
  }

  /**
   * AEREI SULLA SPIAGGIA: the planes the beachheads need stay out of Hard's attacks. Nothing with
   * the switch off.
   */
  private void reserveBeachPlanes(final GameData data, final GamePlayer player) {
    if (!AereiSpiaggia.attiva(data, player)
        || !(ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning)) {
      return;
    }
    try {
      initializeData();
      prepareData(data);
      attendiCalcolatore(data, player);
      initializeData();
      final java.util.Set<games.strategy.engine.data.Unit> keep =
          new java.util.LinkedHashSet<>(tuning.combatHeldUnits(getProData()));
      keep.removeIf(u -> !u.isOwnedBy(player) || !data.getUnits().getUnits().contains(u));
      final java.util.Set<games.strategy.engine.data.Unit> planes =
          AereiSpiaggia.riserva(
              getProData(), getCalc(), SbarcoComune.arrivi(data, player, tuning.p6a()));
      if (!keep.addAll(planes)) {
        return;
      }
      tuning.holdCombat(data, player, keep);
      if (hasStoredCombatMove()) {
        forgetStoredCombatMove();
      }
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "aerei spiaggia, reserve failed: " + e);
    }
  }

  /**
   * Step P1: the task's combat move (attack on an enemy force, landing) and non-combat move (fleet,
   * transports, planes) before Hard's; Hard leaves the task's units where they are and, in the
   * combat move, plans again on the real board. Nothing with the switch off.
   */
  private void playTask(
      final boolean nonCombat,
      final IMoveDelegate moveDel,
      final GameData data,
      final GamePlayer player) {
    if (!Compiti.attivo(data, player)
        || !(ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning)) {
      return;
    }
    try {
      initializeData();
      prepareData(data);
      attendiCalcolatore(data, player);
      if (nonCombat) {
        final java.util.Set<games.strategy.engine.data.Unit> held =
            Compiti.nonCombattimento(getProData(), getCalc(), moveDel, player);
        if (!held.isEmpty()) {
          tuning.holdForOperation(data, player, held);
        }
        return;
      }
      final java.util.Set<games.strategy.engine.data.Unit> moved =
          Compiti.combattimento(getProData(), getCalc(), moveDel, player);
      initializeData();
      final java.util.Set<games.strategy.engine.data.Unit> keep =
          new java.util.LinkedHashSet<>(tuning.combatHeldUnits(getProData()));
      keep.removeIf(u -> !u.isOwnedBy(player) || !data.getUnits().getUnits().contains(u));
      keep.addAll(moved);
      keep.addAll(Compiti.trattenute(data, player));
      tuning.holdCombat(data, player, keep);
      if (!moved.isEmpty() && hasStoredCombatMove()) {
        forgetStoredCombatMove();
      }
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "Task move failed: " + e);
    }
  }

  /**
   * Step R3a: the coordinated landing decided at the purchase lands with all its load before Hard's
   * combat move; Hard leaves those units and the ones held in preparation, and plans again on the
   * real board. Nothing with the switch off.
   */
  private void playCoordinatedLanding(
      final IMoveDelegate moveDel, final GameData data, final GamePlayer player) {
    final boolean convoy = ConvoglioItalia.attivo(data, player);
    if (!(SbarcoCoordinato.attivo(data, player) || convoy)
        || !(ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning)) {
      return;
    }
    try {
      initializeData();
      prepareData(data);
      attendiCalcolatore(data, player);
      // step R6c: the Italian convoy lands on an African target (no Axis base there)
      final java.util.Set<games.strategy.engine.data.Unit> moved =
          convoy
              ? ConvoglioItalia.combattimento(getProData(), getCalc(), moveDel, player)
              : SbarcoCoordinato.combattimento(getProData(), getCalc(), moveDel, player);
      if (moved.isEmpty()) {
        return;
      }
      initializeData();
      final java.util.Set<games.strategy.engine.data.Unit> keep =
          new java.util.LinkedHashSet<>(tuning.combatHeldUnits(getProData()));
      keep.removeIf(u -> !u.isOwnedBy(player) || !data.getUnits().getUnits().contains(u));
      keep.addAll(moved);
      tuning.holdCombat(data, player, keep);
      if (hasStoredCombatMove()) {
        forgetStoredCombatMove();
      }
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "Coordinated landing failed: " + e);
    }
  }

  /**
   * Step P6 (A): the loaded transports land together before Hard's combat move, or wait on board;
   * Hard then plans its combat move again without them. Nothing with the switch off.
   */
  private void playConcentratedLanding(
      final IMoveDelegate moveDel, final GameData data, final GamePlayer player) {
    if (!SbarcoConcentrato.attivo(data, player)
        || !(ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning)) {
      return;
    }
    try {
      initializeData();
      prepareData(data);
      attendiCalcolatore(data, player);
      initializeData();
      MemoriaSbarchi.leggi(data, player, tuning.p6a());
      tuning.p6a().ovest.trattenuti = 0;
      // SBARCO COMUNE: what joins the USA's landing is out of the own landings and Hard's attacks
      final java.util.Set<games.strategy.engine.data.Unit> joint =
          new java.util.LinkedHashSet<>(
              SbarcoComune.riserva(getProData(), getCalc(), tuning.p6a()));
      // SBARCO UK: the UK lands first where the beach holds (switch off: nothing)
      final java.util.Set<games.strategy.engine.data.Unit> first =
          tuning.p6a().sbarcoComune == null
              ? SbarcoUk.combattimento(getProData(), getCalc(), moveDel, tuning.p6a())
              : java.util.Set.of();
      if (!first.isEmpty()) {
        initializeData();
        joint.addAll(first);
      }
      // EGITTO UK: the troops near gather in the African base (switch off: nothing)
      joint.addAll(EgittoUk.combattimento(getProData(), getCalc(), moveDel));
      // SPIAGGIA COMUNE: the troops and transports getting ready stay at home (off: nothing)
      joint.addAll(SpiaggiaComune.tenute(getProData(), getCalc(), tuning.p6a(), null));
      // AVANZATA IN MASSA: the landed force attacks together, before the garrisons are decided
      // (switch off: nothing)
      final java.util.Set<games.strategy.engine.data.Unit> mass =
          AvanzataMassa.combattimento(getProData(), getCalc(), moveDel, tuning.p6a());
      if (!mass.isEmpty()) {
        initializeData();
        joint.addAll(mass);
      }
      // TIENI TESTA: the garrisons of the bridgeheads and what feeds them (switch off: nothing)
      joint.addAll(TieniTesta.riserva(getProData(), getCalc(), tuning.p6a()));
      final java.util.Set<games.strategy.engine.data.Unit> moved =
          new java.util.LinkedHashSet<>(
              SbarcoConcentrato.combattimento(getProData(), getCalc(), moveDel, tuning.p6a()));
      MemoriaSbarchi.scrivi(data, player, tuning.p6a());
      moved.addAll(joint);
      // step ORCHESTRATORE OVEST: the phase of the round (pressure or landing) and why
      if (FronteOvest.attivo(data, player)) {
        FronteOvest.fineCombattimento(
            data,
            player,
            tuning.p6a().ovest,
            !tuning.p6a().sbarchi.isEmpty(),
            SbarcoConcentrato.caricati(data, player).size(),
            tuning.p6a().ovest.trattenuti,
            tuning.p6a().sbarchi.stream().map(s -> s.bersaglio).toList());
      }
      if (moved.isEmpty()) {
        return;
      }
      initializeData();
      final java.util.Set<games.strategy.engine.data.Unit> keep =
          new java.util.LinkedHashSet<>(tuning.combatHeldUnits(getProData()));
      keep.removeIf(u -> !u.isOwnedBy(player) || !data.getUnits().getUnits().contains(u));
      keep.addAll(moved);
      tuning.holdCombat(data, player, keep);
      if (hasStoredCombatMove()) {
        forgetStoredCombatMove();
      }
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "P6 concentrated landing failed: " + e);
    }
  }

  /**
   * Step R6 (0): the battle calculator copies the game in the background ({@code setGameData});
   * Pro+ writes its state in the game properties without the game's lock, so a copy running at the
   * same time broke ("Error while trying to set GameData": ConcurrentModificationException, a
   * corrupted copy) and a worker failing on a corrupted copy left the others running, so the next
   * estimate found one busy ("Can't calculate while operation is still running!"). Pro+ therefore
   * waits for every copy it starts: nothing of the calculator runs while its code runs. Only a
   * wait, the same calculator: no decision changes.
   */
  @Override
  protected void prepareData(final GameData data) {
    final java.util.Optional<games.strategy.triplea.odds.calculator.IBattleCalculator> bc =
        CampagnaOmbraMisure.calcolatore(getCalc());
    if (bc.isEmpty()) {
      super.prepareData(data);
      return;
    }
    attendi(bc.get().setGameData(data));
  }

  /** Step R6 (0): waits for a copy of the calculator (at most {@link #ATTESA_S} seconds). */
  static void attendi(final java.util.concurrent.Future<?> copy) {
    try {
      copy.get(ATTESA_S, java.util.concurrent.TimeUnit.SECONDS);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (final java.util.concurrent.ExecutionException
        | java.util.concurrent.TimeoutException e) {
      ProLogger.warn(LOG_PREFIX + "Calculator copy not awaited: " + e);
    }
  }

  /**
   * Step R6 (0): at the start of every phase, waits until the background work of the calculator (a
   * copy started by another AI of the game, workers still running after a failed estimate) is over,
   * before Pro+ writes the game properties.
   */
  static void attendiCopie() {
    java.util.concurrent.ForkJoinPool.commonPool()
        .awaitQuiescence(ATTESA_S, java.util.concurrent.TimeUnit.SECONDS);
  }

  static final long ATTESA_S = 120;

  /**
   * Step STRATEGA LLM: waits until the battle calculator has copied the game data set by {@link
   * #prepareData} (it copies it in the background), so that writing game properties right after
   * does not race with the copy. One tiny battle of 1 unit against 1 unit.
   */
  protected void attendiCalcolatore(final GameData data, final GamePlayer player) {
    games.strategy.engine.data.Unit mine = null;
    games.strategy.engine.data.Unit enemy = null;
    games.strategy.engine.data.Territory where = null;
    for (final games.strategy.engine.data.Territory t : data.getMap().getTerritories()) {
      if (t.isWater()) {
        continue;
      }
      if (mine == null) {
        mine =
            t
                .getMatches(
                    games.strategy.triplea.delegate.Matches.unitIsOwnedBy(player)
                        .and(games.strategy.triplea.delegate.Matches.unitIsLand())
                        .and(games.strategy.triplea.delegate.Matches.unitIsNotInfrastructure()))
                .stream()
                .findFirst()
                .orElse(null);
      }
      if (enemy == null) {
        enemy =
            t
                .getMatches(
                    games.strategy.triplea.delegate.Matches.unitIsEnemyOf(player)
                        .and(games.strategy.triplea.delegate.Matches.unitIsLand())
                        .and(games.strategy.triplea.delegate.Matches.unitIsNotInfrastructure()))
                .stream()
                .findFirst()
                .orElse(null);
        where = enemy == null ? null : t;
      }
      if (mine != null && enemy != null) {
        break;
      }
    }
    if (mine != null && enemy != null) {
      try {
        getCalc()
            .calculateBattleResults(getProData(), where, List.of(mine), List.of(enemy), List.of());
      } catch (final RuntimeException e) {
        // only a wait; step R6 (0): a failed estimate may leave workers running
        attendiCopie();
      }
    }
  }

  /** The joint operation's lines and events in the diary (only while the diary is on). */
  static void report(final GameData data, final OperazioniCongiunte.Esito result) {
    if (!result.righe().isEmpty()) {
      DiaryRecorder.jointOperation(data, result.righe(), result.eventi());
    }
  }

  /**
   * Step PROVA DI VALORE: the counts of the check against Hard saved in the game, in the games
   * where they mean something (Pro+ nudo, with or without a joint operation).
   */
  private void saveCheck(final GameState data, final GamePlayer player) {
    final ControlloTuning check = ControlloTuning.of(getProData().getTuning());
    if (check == null) {
      return;
    }
    final var alliance = ProPlusSettings.allianceOf(data, player);
    if (alliance.isEmpty()
        || !Ablazione.spenti(data.getProperties(), alliance.get())
            .containsAll(java.util.EnumSet.allOf(Ablazione.Componente.class))) {
      return;
    }
    try {
      check.salva(data.getProperties(), player.getName());
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "Check against Hard not saved: " + e);
    }
  }

  /**
   * Step OPERAZIONI ANFIBIE: the plan's amphibious operations move first (load, transit, shuttle);
   * the Pro AI's non-combat move then leaves the units they hold where they are.
   */
  private void playAmphibiousOperations(
      final IMoveDelegate moveDel, final GameData data, final GamePlayer player) {
    if (!(ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning)) {
      return;
    }
    final var plan = PianoAttivo.of(data, player);
    final boolean operations = plan.filter(p -> !p.getOperazioni().isEmpty()).isPresent();
    // step 3d-1: troops stuck aboard go back ashore (every plan with counter-moves, not N)
    final boolean bringBack = plan.filter(p -> p.getPiano().contromosse()).isPresent();
    // step 3d-2: the delay tools whose switch is on (never with plan N)
    final boolean delay = bringBack && hasDelayTools(plan.get(), data, player);
    if (!operations && !bringBack) {
      tuning.hold(data, player, java.util.Set.of());
      return;
    }
    try {
      initializeData();
      prepareData(data);
      final java.util.Set<games.strategy.engine.data.Unit> held = new java.util.HashSet<>();
      final List<OperazioniAnfibie.Rapporto> reports = new java.util.ArrayList<>();
      if (bringBack) {
        try {
          final OperazioniAnfibie.Esito back =
              OperazioniAnfibie.rientro(getProData(), getCalc(), moveDel, plan.get());
          held.addAll(back.tenute());
          reports.addAll(back.rapporti());
          if (!back.rapporti().isEmpty()) {
            // the units moved: the operations see the board after the moves
            initializeData();
            prepareData(data);
          }
        } catch (final RuntimeException e) {
          ProLogger.warn(LOG_PREFIX + "Troops aboard check failed: " + e);
        }
      }
      if (operations) {
        final OperazioniAnfibie.Esito result =
            OperazioniAnfibie.esegui(getProData(), getCalc(), moveDel, plan.get());
        held.addAll(result.tenute());
        reports.addAll(result.rapporti());
      }
      Runnable delayDiary = () -> {};
      if (delay) {
        try {
          if (!held.isEmpty()) {
            // the operations moved: the tools see the board after the moves
            initializeData();
            prepareData(data);
          }
          delayDiary = playDelayTools(moveDel, data, player, plan.get(), held);
        } catch (final RuntimeException e) {
          ProLogger.warn(LOG_PREFIX + "Delay tools failed: " + e);
        }
      }
      tuning.hold(data, player, held);
      if (IndicazioniP4.interno(getProData().getRecorder()) instanceof DiaryRecorder diary
          && !reports.isEmpty()) {
        diary.amphibiousOperations(
            getProData(),
            reports,
            tuning.operationPurchases(player, data.getSequence().getRound()));
      }
      // after the operations' diary block, which starts the non-combat text
      delayDiary.run();
      saveReports(data, player, reports);
      reports.forEach(
          r ->
              ProLogger.info(
                  LOG_PREFIX
                      + "Operation "
                      + r.operazione()
                      + ": "
                      + r.stato().testo()
                      + ", transports "
                      + r.trasporti()
                      + ", aboard "
                      + r.truppeABordo()
                      + ", escort "
                      + r.scorta()
                      + (r.motivo().isEmpty() ? "" : ", " + r.motivo())));
    } catch (final RuntimeException e) {
      ProLogger.warn(LOG_PREFIX + "Amphibious operations failed: " + e);
      tuning.hold(data, player, java.util.Set.of());
    }
  }

  /**
   * Strategic contract: the last report of each operation, shown to the decider in the next input
   * ({@code ultimo_rapporto}).
   */
  private static void saveReports(
      final GameData data,
      final GamePlayer player,
      final List<OperazioniAnfibie.Rapporto> reports) {
    final var alliance = ProPlusSettings.allianceOf(data, player);
    if (alliance.isEmpty()) {
      return;
    }
    for (final OperazioniAnfibie.Rapporto r : reports) {
      try {
        final com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        o.addProperty("round", data.getSequence().getRound());
        o.addProperty("nazione", r.nazione());
        o.addProperty("stato", r.stato().testo());
        o.addProperty("trasporti", r.trasporti());
        o.addProperty("truppe_a_bordo", r.truppeABordo());
        o.addProperty("scorta", r.scorta());
        o.addProperty("sbarcate", r.sbarcate());
        r.bersaglio().ifPresent(b -> o.addProperty("bersaglio", b));
        if (r.bersaglio().isPresent()) {
          o.addProperty("win_bersaglio", Math.round(r.winStimata()));
        }
        r.valutazione()
            .ifPresent(
                v -> {
                  o.addProperty("testa_di_ponte", v.territorio());
                  o.addProperty("tenuta_stimata", v.tenuta());
                });
        r.accumulo()
            .ifPresent(
                a -> {
                  o.addProperty("win_accumulo", Math.round(a.win()));
                  o.addProperty("soglia_accumulo", Math.round(a.soglia()));
                });
        if (!r.motivo().isEmpty()) {
          o.addProperty(
              "motivo",
              r.motivo().length() > 160 ? r.motivo().substring(0, 160) + "..." : r.motivo());
        }
        games.strategy.triplea.ai.proplus.strategia.Ingresso.salvaRapporto(
            data.getProperties(), alliance.get(), r.operazione(), o);
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "Operation report not saved: " + e);
      }
    }
  }

  /**
   * Whether a delay tool is on for the nation, or the nation has a record of the tools from an
   * earlier turn (its losses are counted and the record cleared).
   */
  private static boolean hasDelayTools(
      final PianoAttivo plan, final GameData data, final GamePlayer player) {
    return games.strategy.triplea.ai.proplus.strategia.Tattiche.STRUMENTI.stream()
            .anyMatch(t -> plan.tattica(t, (String) null).isPresent())
        || data.getProperties().get(StrumentiRitardo.PROPERTY_PREFIX + player.getName()) != null;
  }

  /**
   * Step 3d-2: blocks, fighting retreat and naval blocks in the real non-combat move, after the
   * amphibious operations ({@code held}: their units, to which the tools' units are added).
   */
  private Runnable playDelayTools(
      final IMoveDelegate moveDel,
      final GameData data,
      final GamePlayer player,
      final PianoAttivo plan,
      final java.util.Set<games.strategy.engine.data.Unit> held) {
    final StrumentiRitardo.Esito result =
        StrumentiRitardo.esegui(getProData(), getCalc(), moveDel, plan, held);
    held.addAll(result.tenute());
    final List<PianoAttivo.Caccia> hunted =
        huntRound == data.getSequence().getRound() ? hunt : List.of();
    final java.util.Set<String> onMap = new java.util.HashSet<>();
    data.getMap()
        .getTerritories()
        .forEach(t -> t.getUnits().forEach(u -> onMap.add(u.getId().toString())));
    final int sunk =
        (int)
            hunted.stream()
                .flatMap(c -> c.trasporti().stream())
                .filter(id -> !onMap.contains(id))
                .count();
    final StrumentiRitardo.Perdite lost = StrumentiRitardo.registra(data, player, result, hunted);
    result.azioni().forEach(a -> ProLogger.info(LOG_PREFIX + a.testo()));
    if (IndicazioniP4.interno(getProData().getRecorder()) instanceof DiaryRecorder diary) {
      return () -> diary.delayTools(getProData(), result, hunted, sunk, lost);
    }
    return () -> {};
  }

  @Override
  protected void place(
      final boolean placeForBid,
      final IAbstractPlaceDelegate placeDelegate,
      final GameState data,
      final GamePlayer player) {
    attendiCopie();
    logPhase(data, player, placeForBid ? "bid place" : "place");
    // step R2b: the units placed for the commitment are followed by id (nothing with the switch
    // off)
    final java.util.Set<String> before =
        placeForBid ? java.util.Set.of() : Impegno.primaDelPiazzamento(data, player);
    // step P15 (B3): the units that hold Ukraine placed there before Hard (switch off: nothing)
    if (!placeForBid && data instanceof GameData gameData && UcrainaPresidio.attivo(data, player)) {
      try {
        initializeData();
        prepareData(gameData);
        attendiCalcolatore(gameData, player);
        initializeData();
        UcrainaPresidio.piazzamento(getProData(), getCalc(), placeDelegate);
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "P15 placement failed: " + e);
      }
    }
    // step ALLEATI FORTI: the land units bought placed in the fortress before Hard (switch off:
    // nothing)
    if (!placeForBid && LeningradoFortezza.attivo(data, player)) {
      try {
        initializeData();
        LeningradoFortezza.piazzamento(getProData(), placeDelegate);
      } catch (final RuntimeException e) {
        ProLogger.warn(LOG_PREFIX + "Alleati forti, fortress placement failed: " + e);
      }
    }
    super.place(placeForBid, placeDelegate, data, player);
    if (!placeForBid) {
      LeveP15.fineTurno(data, player);
    }
    if (!placeForBid) {
      // step R5: no background copy of the calculator while the followed ids are written
      if (data instanceof GameData gameData && AlleatiR5.attivo(gameData, player)) {
        attendiCalcolatore(gameData, player);
      }
      Impegno.dopoIlPiazzamento(data, player, before);
      // step P13: the units really in the captured factories after the placement (register)
      if (FabbricheTenute.attivo(data, player)) {
        FabbricheTenute.dopoPiazzamento(data, player);
      }
    }
    saveCheck(data, player);
  }

  /**
   * Marks the start of a phase in the AI log. The round header is opened first (as ProAi does), so
   * the marker shows under the right player and round.
   */
  private void logPhase(final GameState data, final GamePlayer player, final String phase) {
    final int round = data.getSequence().getRound();
    ProLogUi.notifyStartOfRound(round, player.getName());
    if (round != loggedRound) {
      loggedRound = round;
      // step ABLAZIONE: without the general staff, no plan, no evaluation, no orders
      if (!Ablazione.attivo(data, player, Ablazione.Componente.PIANO)) {
        ProLogger.info(turnStartLine(data, player) + ", ablation: no general staff");
        ProLogger.info(LOG_PREFIX + player.getName() + " " + phase);
        return;
      }
      fixPlan(data, player);
      if (ProPlusTuning.unwrap(getProData().getTuning()) instanceof ProPlusTuning tuning) {
        tuning.forgetPlan();
      }
      // step 3c, observation only: the alliance's general staff at the start of the round
      try {
        Valutazione.inizioRound(data, player).ifPresent(r -> DiaryRecorder.allianceRound(data, r));
      } catch (final RuntimeException e) {
        ProLogger.warn("[Pro+] General staff check failed: " + e);
      }
      // LLM step: the turn orders of this nation (asked only with an LLM strategist)
      try {
        OrdiniTurno.inizioTurno(data, player).ifPresent(r -> DiaryRecorder.nationOrders(data, r));
      } catch (final RuntimeException e) {
        ProLogger.warn("[Pro+] Turn orders failed: " + e);
      }
      ProLogger.info(turnStartLine(data, player));
    }
    ProLogger.info(LOG_PREFIX + player.getName() + " " + phase);
  }

  /**
   * Fixes the alliance's plan in the game the first time one of its Pro+ players plays (real game,
   * not a simulation copy: the phases get the real game data). It never changes afterwards.
   */
  static void fixPlan(final GameState data, final GamePlayer player) {
    ProPlusSettings.allianceOf(data, player)
        .ifPresent(
            alliance ->
                Strategie.forGame(data)
                    .ifPresent(strategia -> StatoMaggiore.fix(data, alliance, strategia)));
  }

  /**
   * Eg: "[Pro+] Germans round 3, alliance Axis, risk 3 Equilibrato, attack win% desired 80 /
   * minimum 60 (normal dice), plan A Barbarossa, fase R3+ (fixed in round 1), fronts Ovest 2 Cauto,
   * Est 4 Audace, ...".
   */
  static String turnStartLine(final GameState data, final GamePlayer player) {
    final RiskLevel risk = ProPlusSettings.riskLevelFor(data, player);
    final boolean lowLuck = ProPlusTuning.isLowLuck(data);
    return baseLine(data, player, risk, lowLuck)
        + PianoAttivo.of(data, player).map(ProPlusAi::planText).orElse(", no plan");
  }

  private static String planText(final PianoAttivo plan) {
    final StringBuilder sb = new StringBuilder(", plan ").append(plan.label());
    plan.getRoundInizio().ifPresent(r -> sb.append(" (fixed in round ").append(r).append(')'));
    sb.append(", fronts");
    plan.livelliPerFronte()
        .forEach(
            (front, level) ->
                sb.append(' ')
                    .append(front)
                    .append(' ')
                    .append(level.getLevel())
                    .append(' ')
                    .append(level.getLabel())
                    .append(','));
    sb.setLength(sb.length() - 1);
    if (!plan.getObiettivi().isEmpty()) {
      sb.append(", objectives ");
      sb.append(
          String.join(
              ", ", plan.getObiettivi().stream().map(o -> o.label() + " " + o.peso()).toList()));
    }
    return sb.toString();
  }

  private static String baseLine(
      final GameState data, final GamePlayer player, final RiskLevel risk, final boolean lowLuck) {
    return String.format(
        Locale.ROOT,
        "%s%s round %d, alliance %s, risk %d %s, attack win%% desired %.0f / minimum %.0f (%s)",
        LOG_PREFIX,
        player.getName(),
        data.getSequence().getRound(),
        ProPlusSettings.allianceOf(data, player).orElse("-"),
        risk.getLevel(),
        risk.getLabel(),
        risk.desiredWinPercentage(lowLuck),
        risk.minimumWinPercentage(lowLuck),
        lowLuck ? "Low Luck" : "normal dice");
  }
}
