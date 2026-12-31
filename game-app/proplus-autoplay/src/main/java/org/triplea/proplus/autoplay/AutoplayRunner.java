package org.triplea.proplus.autoplay;

import com.google.gson.JsonObject;
import games.strategy.engine.ClientFileSystemHelper;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.engine.framework.GameRunner;
import games.strategy.engine.framework.ServerGame;
import games.strategy.engine.framework.startup.ui.PlayerTypes;
import games.strategy.engine.player.Player;
import games.strategy.engine.random.IRandomSource;
import games.strategy.net.LocalNoOpMessenger;
import games.strategy.net.Messengers;
import games.strategy.net.websocket.ClientNetworkBridge;
import games.strategy.triplea.ai.proplus.ProPlusAi;
import games.strategy.triplea.ai.proplus.ProPlusSettings;
import games.strategy.triplea.ai.proplus.RiskLevel;
import games.strategy.triplea.ai.proplus.diario.DiarySettings;
import games.strategy.triplea.ai.proplus.strategia.Decisore;
import games.strategy.triplea.ai.proplus.strategia.Decisori;
import games.strategy.triplea.ai.proplus.strategia.StatoMaggiore;
import games.strategy.triplea.ai.proplus.strategia.llm.Modalita;
import games.strategy.triplea.settings.ClientSetting;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.sonatype.goodies.prefs.memory.MemoryPreferences;
import org.triplea.game.server.HeadlessLaunchAction;

/**
 * Pro+ autoplay: one AI vs AI game without a GUI (Pro+ or Hard per alliance, seeded game dice),
 * with the decision diary and a summary ({@link Riepilogo}) written after every round, so a game
 * stopped by the time limit (or killed) still leaves a partial summary. {@code confronto <folder>}
 * instead writes the comparison of the games in {@code folder} ({@link RiepilogoGenerale}).
 *
 * <p>Same game set-up as the committed bench ({@code ProPlusBenchTest}): map XML parsed directly,
 * no map resources, no autosaves, AI pauses 0.
 */
@Slf4j
public final class AutoplayRunner {
  static final String DIARY_FOLDER = "diario";

  private final AutoplayOptions options;
  private final long start = System.currentTimeMillis();

  /** Step VARIANZA: time per nation and turn, machine (measures only). */
  private final Tempi tempi = new Tempi();

  private volatile boolean finished;

  /** Step PARTITA COMPLETA: the map's victory checked at every end of round (--fino-a-vittoria). */
  @javax.annotation.Nullable private Vittoria vittoria;

  private AutoplayRunner(final AutoplayOptions options) {
    this.options = options;
  }

  public static void main(final String[] args) {
    int code;
    try {
      if (args.length > 0 && "confronto".equals(args[0])) {
        code = RiepilogoGenerale.run(Arrays.copyOfRange(args, 1, args.length));
      } else if (args.length > 0 && "qualita".equals(args[0])) {
        code = TestQualita.run(Arrays.copyOfRange(args, 1, args.length));
      } else {
        code = new AutoplayRunner(AutoplayOptions.parse(args)).play();
      }
    } catch (final IllegalArgumentException e) {
      log.error(e.getMessage());
      code = 2;
    } catch (final Exception e) {
      log.error("Autoplay fallito", e);
      code = 1;
    }
    // AI and game threads may still be alive: end the process here
    System.exit(code);
  }

  /** One game with these command line options (step PARTITA COMPLETA: used by the tests). */
  static int playGame(final String[] args) throws Exception {
    return new AutoplayRunner(AutoplayOptions.parse(args)).play();
  }

  private int play() throws Exception {
    final Path output = options.output().toAbsolutePath();
    Files.createDirectories(output);
    setUp(output.resolve(DIARY_FOLDER));
    // a saved game (.tsvg) goes on from where it was, with the players and switches given here
    final GameData data =
        options.mappa().toString().endsWith(".tsvg")
            ? games.strategy.engine.framework.GameDataManager.loadGame(options.mappa())
                .orElseThrow()
            : GameParser.parse(options.mappa(), false).orElseThrow();
    final Monitor monitor = new Monitor(data);
    configure(data, monitor);
    vittoria = options.finoAVittoria() ? new Vittoria(data, monitor::allianceOf) : null;

    profiloCaselle(output);
    final Set<Player> players = new LinkedHashSet<>();
    final boolean allHard =
        monitor.alliances().keySet().stream()
            .allMatch(a -> AutoplayOptions.HARD.equals(options.tipo(a)));
    for (final GamePlayer p : data.getPlayerList().getPlayers()) {
      final String type =
          ProPlusSettings.allianceOf(data, p)
              .map(options::tipo)
              .orElse(allHard ? AutoplayOptions.HARD : AutoplayOptions.PROPLUS);
      players.add(
          AutoplayOptions.HARD.equals(type)
              ? PlayerTypes.PRO_AI.newPlayerWithName(p.getName())
              : AutoplayOptions.EUROPA1940.equals(type)
                  ? new games.strategy.triplea.ai.proplus.ProPlusEuropa1940Ai(
                      p.getName(),
                      games.strategy.triplea.ai.proplus.ProPlusEuropa1940Ai.PLAYER_LABEL)
                  : AutoplayOptions.STRATEGA.equals(type)
                      ? new games.strategy.triplea.ai.proplus.ProPlusStrategaAi(
                          p.getName(),
                          games.strategy.triplea.ai.proplus.ProPlusStrategaAi.PLAYER_LABEL)
                      : new ProPlusAi(p.getName(), ProPlusAi.PLAYER_LABEL));
    }
    final HeadlessLaunchAction launchAction = new HeadlessLaunchAction(null);
    final ServerGame game =
        new ServerGame(
            data,
            players,
            new HashMap<>(),
            new Messengers(new LocalNoOpMessenger()),
            ClientNetworkBridge.NO_OP_SENDER,
            launchAction);
    game.setDelegateAutosavesEnabled(false);
    seedDice(game, options.seme());
    data.getGameLoader().startGame(game, players, launchAction, null);
    game.setStopGameOnDelegateExecutionStop(true);

    final String gameName = data.getGameName();
    Runtime.getRuntime()
        .addShutdownHook(
            new Thread(
                () -> {
                  if (!finished) {
                    monitor.snapshotPartialRound();
                    write(gameName, monitor, "parziale: processo interrotto", false, false);
                  }
                }));
    write(gameName, monitor, "in corso", false, false);
    final RegistroMosse mosse = new RegistroMosse(data, output);

    final long limit = options.minuti() * 60_000L;
    String status = "completata";
    boolean roundCap = false;
    int code = 0;
    int round = monitor.currentRound();
    log.info("AUTOPLAY {} - round {}", Riepilogo.name(options), round);
    try {
      while (!game.isGameOver() && monitor.currentRound() <= options.round()) {
        if (System.currentTimeMillis() - start > limit) {
          status =
              vittoria != null
                  ? "stallo: tetto di " + options.minuti() + " minuti senza vincitore"
                  : "parziale: superato il limite di " + options.minuti() + " minuti";
          break;
        }
        monitor.beforeStep();
        final var step = game.getData().getSequence().getStep();
        final String stepNation = step.getPlayerId() == null ? "" : step.getPlayerId().getName();
        final int stepRound = game.getData().getSequence().getRound();
        // step PARTITA COMPLETA: the map's victory tested where the engine tests it, when the
        // end-of-round step starts (every nation has played round N, the sequence is still at N)
        final boolean won =
            vittoria != null
                && step.getDelegate() instanceof games.strategy.triplea.delegate.EndRoundDelegate
                && vittoria.endOfRound(stepRound);
        final long stepStart = System.nanoTime();
        game.runNextStep();
        tempi.step(
            stepNation, stepRound, step.getName(), (System.nanoTime() - stepStart) / 1_000_000);
        monitor.afterStep();
        mosse.step(stepRound, step.getName(), stepNation);
        if (monitor.currentRound() != round) {
          round = monitor.currentRound();
          log.info("AUTOPLAY round {} after {} s", round, seconds());
          write(gameName, monitor, "in corso", false, false);
        }
        if (won) {
          log.info(
              "AUTOPLAY vittoria {} al round {} dopo {} s",
              vittoria.winner().orElse("?"),
              stepRound,
              seconds());
          break;
        }
      }
      if (vittoria != null
          && vittoria.winner().isEmpty()
          && status.equals("completata")
          && !game.isGameOver()) {
        status = "stallo: tetto di " + options.round() + " round senza vincitore";
        roundCap = true;
      }
    } catch (final RuntimeException e) {
      log.error("Errore durante la partita", e);
      status = "errore: " + e;
      code = 1;
    }
    final boolean victory = vittoria != null && vittoria.winner().isPresent();
    if (!victory
        && !roundCap
        && (!status.equals("completata") || monitor.currentRound() <= options.round())) {
      monitor.snapshotPartialRound();
    }
    finished = true;
    mosse.close();
    write(gameName, monitor, status, true, game.isGameOver());
    log.info("AUTOPLAY done in {} s: {}", seconds(), status);
    try {
      game.stopGame();
    } catch (final RuntimeException e) {
      log.warn("stopGame: {}", e.toString());
    }
    return code;
  }

  /** Plans and risk levels in the game properties, as the Pro+ settings dialog does. */
  /**
   * Step PF1: the boxes of the panel written in a profile of this game (as the panel's OK does);
   * the "Pro+ (Europe 1940)" players read them. Without the option nothing is written.
   */
  private void profiloCaselle(final Path output) throws java.io.IOException {
    if (options.profiloCaselle().isEmpty()) {
      return;
    }
    final Path folder = output.resolve("profilo");
    Files.createDirectories(folder);
    System.setProperty(
        games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega.FOLDER_PROPERTY,
        folder.toString());
    final var profile = games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega.carica();
    final String allies = options.profiloCaselle().get("Allies");
    final String axis = options.profiloCaselle().get("Axis");
    if (allies != null) {
      // step ALLEATI FORTI: "forti" = the box "Alleati forti" (on top of "Alleati consigliati")
      final boolean strong = "forti".equalsIgnoreCase(allies);
      profile.setAlleatiConsigliati(strong || "si".equalsIgnoreCase(allies));
      profile.setAlleatiForti(strong);
    }
    if (axis != null) {
      profile.setAsseConsigliato("si".equalsIgnoreCase(axis));
    }
    profile.salva();
  }

  private void configure(final GameData data, final Monitor monitor) {
    for (final String alliance : monitor.alliances().keySet()) {
      if (AutoplayOptions.HARD.equals(options.tipo(alliance))) {
        continue;
      }
      options
          .piano(alliance)
          .ifPresent(plan -> StatoMaggiore.setChoice(data.getProperties(), alliance, plan));
      ProPlusSettings.setRiskLevel(
          data.getProperties(),
          alliance,
          options.rischio(alliance).map(AutoplayRunner::riskLevel).orElse(RiskLevel.DEFAULT));
      // strategic contract: the decider of the alliance (rules, or directives from a file)
      final String decider = options.decisore(alliance);
      if (decider.startsWith("file:")) {
        Decisori.set(
            data.getProperties(), alliance, Decisore.FILE, decider.substring("file:".length()));
      } else if (decider.startsWith(AutoplayOptions.LLM)) {
        // LLM strategist through the API key (Claude Haiku: ANTHROPIC_API_KEY of the environment);
        // "llm:<model>" asks another model of the provider (one LLM alliance per game)
        Decisori.set(data.getProperties(), alliance, Modalita.CHIAVE_API.id(), "");
        if (decider.startsWith(AutoplayOptions.LLM + ":")) {
          System.setProperty(
              games.strategy.triplea.ai.proplus.strategia.llm.ClientApi.MODEL_PROPERTY,
              decider.substring(AutoplayOptions.LLM.length() + 1));
        }
      } else {
        Decisori.set(data.getProperties(), alliance, Decisore.REGOLE, "");
      }
      // step ABLAZIONE: Pro+ components turned off for the alliance
      games.strategy.triplea.ai.proplus.Ablazione.set(
          data.getProperties(), alliance, options.ablazione(alliance));
      // step PROVA DI VALORE: the joint operation turned on for the alliance (default off)
      games.strategy.triplea.ai.proplus.OperazioneCongiunta.set(
          data.getProperties(), alliance, options.operazione(alliance));
      // step PROVALLM: an LLM at the operation's decision points (default: the v2 formula)
      games.strategy.triplea.ai.proplus.DecisoreOperazione.set(
          data.getProperties(), alliance, options.decisoreOperazione(alliance));
    }
    games.strategy.triplea.ai.proplus.DecisoreOperazione.setBudget(
        data.getProperties(), options.budgetOperazioni());
    // step P14: switches turned on for "Pro+ (Europe 1940)" on top of the boxes (aerei_corretti)
    for (final String alliance : monitor.alliances().keySet()) {
      // 28/12: switches turned off for "Pro+ (Europe 1940)", also those of the boxes (the baseline)
      if (AutoplayOptions.EUROPA1940.equals(options.tipo(alliance))
          && !options.strategaSpento(alliance).isEmpty()) {
        games.strategy.triplea.ai.proplus.StrategaInterruttori.set(
            data.getProperties(), alliance, options.strategaSpento(alliance));
      }
      if (AutoplayOptions.EUROPA1940.equals(options.tipo(alliance))
          && !options.strategaAcceso(alliance).isEmpty()) {
        games.strategy.triplea.ai.proplus.StrategaInterruttori.accendi(
            data.getProperties(), alliance, options.strategaAcceso(alliance));
      }
      // step P16: the share of fast units of germania_veloce (default: the data file)
      if (!AutoplayOptions.HARD.equals(options.tipo(alliance))) {
        games.strategy.triplea.ai.proplus.LeveP16.setQuota(
            data.getProperties(), alliance, options.quotaVeloce(alliance));
        // step RETE DI SBARCHI: the hold threshold of rete_sbarchi (default: the data file)
        games.strategy.triplea.ai.proplus.ReteSbarchi.setTenuta(
            data.getProperties(), alliance, options.reteTenuta(alliance));
      }
    }
    if (monitor.alliances().keySet().stream()
        .anyMatch(a -> AutoplayOptions.STRATEGA.equals(options.tipo(a)))) {
      // step STRATEGA LLM: the cap of the game for both levels of the strategist
      games.strategy.triplea.ai.proplus.Stratega.setBudget(
          data.getProperties(), options.budgetOperazioni());
      // step R1: the rule-based baseline instead of the LLM (both levels, no network)
      if (options.strategaRegole()) {
        System.setProperty("proplus.stratega.regole", "true");
      }
      // step R0: the strategist's switches turned off (default: all on)
      for (final String alliance : monitor.alliances().keySet()) {
        if (AutoplayOptions.STRATEGA.equals(options.tipo(alliance))) {
          games.strategy.triplea.ai.proplus.StrategaInterruttori.set(
              data.getProperties(), alliance, options.strategaSpento(alliance));
          games.strategy.triplea.ai.proplus.StrategaInterruttori.accendi(
              data.getProperties(), alliance, options.strategaAcceso(alliance));
          // step R6 (D): the operation's share of the alliance (default: the data file)
          games.strategy.triplea.ai.proplus.Impegno.setQuota(
              data.getProperties(), alliance, options.quotaOperazione(alliance));
        }
      }
      // step C2: the cap of the PUs to the strategy (default: the data file)
      if (options.tettoStrategia() != null) {
        for (final String alliance : monitor.alliances().keySet()) {
          if (AutoplayOptions.STRATEGA.equals(options.tipo(alliance))) {
            games.strategy.triplea.ai.proplus.Stratega.setTettoStrategia(
                data.getProperties(), alliance, options.tettoStrategia());
          }
        }
      }
    }
    for (final String alliance : options.tipi().keySet()) {
      if (!monitor.alliances().containsKey(alliance)) {
        throw new IllegalArgumentException(
            "Alleanza sconosciuta: " + alliance + " (mappa: " + monitor.alliances().keySet() + ")");
      }
    }
  }

  static RiskLevel riskLevel(final String text) {
    try {
      return RiskLevel.fromLevel(Integer.parseInt(text))
          .orElseThrow(() -> new IllegalArgumentException("Rischio 1-5, trovato: " + text));
    } catch (final NumberFormatException e) {
      return Arrays.stream(RiskLevel.values())
          .filter(r -> r.getLabel().toLowerCase(Locale.ROOT).equals(text.toLowerCase(Locale.ROOT)))
          .findFirst()
          .orElseThrow(() -> new IllegalArgumentException("Rischio sconosciuto: " + text));
    }
  }

  private synchronized void write(
      final String gameName,
      final Monitor monitor,
      final String status,
      final boolean last,
      final boolean gameOver) {
    try {
      final Path output = options.output().toAbsolutePath();
      final Optional<String> winner =
          !last
              ? Optional.empty()
              : vittoria != null && vittoria.winner().isPresent()
                  ? vittoria.winner()
                  : monitor.winner();
      final JsonObject json =
          Riepilogo.build(
              options,
              gameName,
              monitor,
              status,
              seconds(),
              winner,
              gameOver,
              Riepilogo.diaryFolder(output.resolve(DIARY_FOLDER)).orElse(null));
      json.add("tempi", tempi.toJson());
      if (vittoria != null) {
        completa(json, status, last);
      }
      Riepilogo.write(output, json);
    } catch (final IOException | RuntimeException e) {
      log.error("Riepilogo non scritto", e);
    }
  }

  /**
   * Step PARTITA COMPLETA: the map's victory checks, the round of the victory, and "stallo" (not an
   * error) for a game that reached a cap without a winner.
   */
  private void completa(final JsonObject json, final String status, final boolean last) {
    json.getAsJsonObject("parametri").addProperty("fino_a_vittoria", true);
    json.add("vittoria", vittoria.toJson());
    final JsonObject outcome = json.getAsJsonObject("esito");
    if (vittoria.winner().isPresent()) {
      outcome.addProperty("round_vittoria", vittoria.winningRound());
      outcome.addProperty(
          "testo",
          "vittoria "
              + Riepilogo.allianceLabel(vittoria.winner().get())
              + " al round "
              + vittoria.winningRound());
    } else if (last && status.startsWith("stallo")) {
      outcome.addProperty("stallo", true);
      outcome.addProperty("testo", status);
    }
  }

  private long seconds() {
    return (System.currentTimeMillis() - start) / 1000;
  }

  private static void setUp(final Path diary) throws IOException {
    HeadlessLaunchAction.setSkipMapResourceLoading(true);
    ClientSetting.setPreferences(new MemoryPreferences());
    ClientSetting.aiMovePauseDuration.setValue(0);
    ClientSetting.aiCombatStepPauseDuration.setValue(0);
    final Path root = Files.createTempDirectory("proplus-autoplay");
    Files.writeString(root.resolve(".triplea-root"), "");
    Files.createDirectories(root.resolve("assets"));
    ClientFileSystemHelper.setCodeSourceFolder(root);
    System.setProperty(GameRunner.TRIPLEA_HEADLESS, "true");
    System.setProperty(games.strategy.triplea.ai.pro.logging.ProLogger.WARNINGS_TO_STDERR, "true");
    Files.createDirectories(diary);
    System.setProperty(DiarySettings.FOLDER_PROPERTY, diary.toString());
  }

  /** Game dice from a seeded source (the battle simulations of the AI stay random). */
  private static void seedDice(final ServerGame game, final long seed) throws Exception {
    final Random random = new Random(seed);
    final IRandomSource source =
        new IRandomSource() {
          @Override
          public int getRandom(final int max, final String annotation) {
            return random.nextInt(max);
          }

          @Override
          public int[] getRandom(final int max, final int count, final String annotation) {
            final int[] values = new int[count];
            for (int i = 0; i < count; i++) {
              values[i] = random.nextInt(max);
            }
            return values;
          }
        };
    final Field field = ServerGame.class.getDeclaredField("randomSource");
    field.setAccessible(true);
    field.set(game, source);
  }
}
