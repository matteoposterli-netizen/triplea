package org.triplea.proplus;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameSequence;
import games.strategy.engine.data.GameStep;
import games.strategy.triplea.settings.ClientSetting;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import lombok.extern.slf4j.Slf4j;

/**
 * "Linea del tempo" (Pro+): in a local game a real save is written at the start of each phase of
 * the human players (start of turn, purchase, combat move, battle, non-combat move, placement) and
 * at the start of each AI turn. The saves are taken between two steps, exactly where the engine's
 * own autosaves are taken, so loading one resumes a consistent game (delegate states and Pro+
 * memory included). The menu "Torna indietro" lists them and reloads the chosen one.
 *
 * <p>Files: {@code <savedGames>/lineaDelTempo/<game id>/R<round>_F<step
 * index>_<nation>_<phase>.tsvg}. The game id is a string property of the game (a save stays
 * loadable by the official TripleA). Kept: the last {@link #ROUND_TENUTI} rounds of the last {@link
 * #PARTITE_TENUTE} games. Writing a point deletes every point at or after it (after going back, the
 * old future is gone as soon as the game moves on).
 */
@Slf4j
public final class LineaDelTempo {
  public static final String PROPRIETA_ID = "Pro+ linea del tempo: id";
  static final int ROUND_TENUTI = 3;
  static final int PARTITE_TENUTE = 3;
  static final String CARTELLA = "lineaDelTempo";
  static final String SEGNO_SALVATA = "salvata.txt";
  private static final String ESTENSIONE = ".tsvg";
  private static final Pattern NOME =
      Pattern.compile("R(\\d{3,})_F(\\d{3,})_([A-Za-z0-9-]+)_([a-z_]+)\\.tsvg");

  private static final AtomicReference<Path> ripresa = new AtomicReference<>();
  private static volatile Runnable avvioRipresa = () -> {};

  private final Path radice;

  /** The phases that get a point in the timeline. */
  public enum Fase {
    INIZIO_TURNO("inizio_turno", "Inizio turno"),
    ACQUISTO("acquisto", "Acquisto"),
    COMBATTIMENTO("combattimento", "Movimento di combattimento"),
    BATTAGLIE("battaglie", "Battaglie"),
    NON_COMBATTIMENTO("non_combattimento", "Movimento non di combattimento"),
    PIAZZAMENTO("piazzamento", "Piazzamento");

    private final String codice;
    private final String nome;

    Fase(final String codice, final String nome) {
      this.codice = codice;
      this.nome = nome;
    }

    public String getNome() {
      return nome;
    }

    static Optional<Fase> daCodice(final String codice) {
      return Stream.of(values()).filter(f -> f.codice.equals(codice)).findFirst();
    }
  }

  /** One point of the timeline: a save file and what it is. */
  public record Voce(Path file, int round, int indice, String nazione, Fase fase) {
    long chiave() {
      return chiaveDi(round, indice);
    }

    static long chiaveDi(final int round, final int indice) {
      return round * 100_000L + indice;
    }

    /** Label for the menu, e.g. "Round 5 · Germania · Movimento di combattimento". */
    public String etichetta() {
      return "Round " + round + " · " + nomeNazione(nazione) + " · " + fase.getNome();
    }
  }

  public LineaDelTempo(final Path radice) {
    this.radice = radice;
  }

  /** The timeline in the user's save game folder. */
  public static LineaDelTempo predefinita() {
    return new LineaDelTempo(ClientSetting.saveGamesFolderPath.getValueOrThrow().resolve(CARTELLA));
  }

  /**
   * Called by the game just before the current step starts. When the step is a point of the
   * timeline, the old points are cleaned and {@code salva} writes the save. Never throws: a failure
   * only costs the point.
   */
  public void primaDellaFase(final GameData data, final Consumer<Path> salva) {
    try {
      final Optional<Punto> punto = punto(data);
      if (punto.isEmpty()) {
        return;
      }
      final Punto p = punto.get();
      final Path cartella = radice.resolve(idPartita(data));
      Files.createDirectories(cartella);
      pulisci(cartella, p.round(), p.indice());
      potaPartite(cartella);
      salva.accept(cartella.resolve(p.nomeFile()));
    } catch (final IOException | RuntimeException e) {
      log.warn("[Pro+] Linea del tempo: punto non salvato", e);
    }
  }

  /**
   * The user saved this game (File > Save) or started it from one of his saves: when the game is
   * closed only the last round is kept (see {@link #allaChiusura}).
   */
  public void segnaSalvataggio(final GameData data) {
    try {
      final Path cartella = radice.resolve(idPartita(data));
      Files.createDirectories(cartella);
      final Path segno = cartella.resolve(SEGNO_SALVATA);
      if (!Files.exists(segno)) {
        Files.writeString(segno, "");
      }
    } catch (final IOException | RuntimeException e) {
      log.warn("[Pro+] Linea del tempo: salvataggio non segnato", e);
    }
  }

  /**
   * Called when the game window closes (Leave Game, Exit, end of the game). Not when the game is
   * closed by "Torna indietro". Game saved by the user: only the points of the last round stay (to
   * go back after loading the save); never saved: the whole folder of the game is deleted.
   */
  public void allaChiusura(final GameData data) {
    if (ripresa.get() != null) {
      return;
    }
    final Object id = data.getProperties().get(PROPRIETA_ID);
    if (!(id instanceof String s) || s.isBlank()) {
      return;
    }
    chiudi(radice.resolve(s));
  }

  /** Whether the game was loaded from a save of the user (not from a point of the timeline). */
  public static boolean daSalvataggioUtente(final GameData data) {
    return data.getSaveGameFileName().filter(nome -> !NOME.matcher(nome).matches()).isPresent();
  }

  static void chiudi(final Path cartella) {
    if (!Files.isDirectory(cartella)) {
      return;
    }
    final List<Voce> voci = voci(cartella);
    final Path segno = cartella.resolve(SEGNO_SALVATA);
    if (Files.exists(segno)) {
      final int ultimo = voci.isEmpty() ? 0 : voci.get(0).round();
      voci.stream().filter(v -> v.round() < ultimo).forEach(v -> cancella(v.file()));
      return;
    }
    voci.forEach(v -> cancella(v.file()));
    try (Stream<Path> resto = Files.list(cartella)) {
      if (resto.findAny().isEmpty()) {
        Files.delete(cartella);
      }
    } catch (final IOException e) {
      log.warn("[Pro+] Linea del tempo: cartella non cancellata {}", cartella, e);
    }
  }

  /** The points of this game, the most recent first. */
  public List<Voce> voci(final GameData data) {
    final Object id = data.getProperties().get(PROPRIETA_ID);
    if (!(id instanceof String s) || s.isBlank()) {
      return List.of();
    }
    return voci(radice.resolve(s));
  }

  static List<Voce> voci(final Path cartella) {
    if (!Files.isDirectory(cartella)) {
      return List.of();
    }
    try (Stream<Path> files = Files.list(cartella)) {
      return files
          .map(LineaDelTempo::leggi)
          .flatMap(Optional::stream)
          .sorted(Comparator.comparingLong(Voce::chiave).reversed())
          .toList();
    } catch (final IOException e) {
      log.warn("[Pro+] Linea del tempo: cartella non leggibile {}", cartella, e);
      return List.of();
    }
  }

  static Optional<Voce> leggi(final Path file) {
    final Matcher m = NOME.matcher(file.getFileName().toString());
    if (!m.matches()) {
      return Optional.empty();
    }
    return Fase.daCodice(m.group(4))
        .map(
            fase ->
                new Voce(
                    file,
                    Integer.parseInt(m.group(1)),
                    Integer.parseInt(m.group(2)),
                    m.group(3),
                    fase));
  }

  /** The point for the current step, if it is one. */
  static Optional<Punto> punto(final GameData data) {
    final GameSequence sequence = data.getSequence();
    final GameStep step = sequence.getStep();
    final GamePlayer player = step.getPlayerId();
    if (player == null || player.isNull()) {
      return Optional.empty();
    }
    final String name = step.getName();
    if (GameStep.isBidStepName(name) || GameStep.isBidPlaceStepName(name)) {
      return Optional.empty();
    }
    final int indice = sequence.getStepIndex();
    final boolean inizioTurno = primoStepDelRound(sequence, indice, player);
    final Optional<Fase> fase = fase(name);
    final Fase scelta;
    if (player.isAi()) {
      if (!inizioTurno) {
        return Optional.empty();
      }
      scelta = Fase.INIZIO_TURNO;
    } else if (fase.isPresent()) {
      scelta = fase.get();
    } else if (inizioTurno) {
      scelta = Fase.INIZIO_TURNO;
    } else {
      return Optional.empty();
    }
    return Optional.of(new Punto(sequence.getRound(), indice, player.getName(), scelta));
  }

  /**
   * Whether no earlier step of the round belongs to the player (bids excluded: some maps list all
   * the bids first; some interleave two nations, e.g. Americans and Chinese, in one turn).
   */
  private static boolean primoStepDelRound(
      final GameSequence sequence, final int indice, final GamePlayer player) {
    for (int i = 0; i < indice; i++) {
      final GameStep prima = sequence.getStep(i);
      if (player.equals(prima.getPlayerId())
          && !GameStep.isBidStepName(prima.getName())
          && !GameStep.isBidPlaceStepName(prima.getName())) {
        return false;
      }
    }
    return true;
  }

  static Optional<Fase> fase(final String stepName) {
    if (GameStep.isPurchaseStepName(stepName)) {
      return Optional.of(Fase.ACQUISTO);
    }
    if (GameStep.isAirborneCombatMoveStepName(stepName)) {
      return Optional.empty();
    }
    if (GameStep.isNonCombatMoveStepName(stepName)) {
      return Optional.of(Fase.NON_COMBATTIMENTO);
    }
    if (GameStep.isCombatMoveStepName(stepName)) {
      return Optional.of(Fase.COMBATTIMENTO);
    }
    if (GameStep.isBattleStepName(stepName)) {
      return Optional.of(Fase.BATTAGLIE);
    }
    if (GameStep.isPlaceStepName(stepName)) {
      return Optional.of(Fase.PIAZZAMENTO);
    }
    return Optional.empty();
  }

  record Punto(int round, int indice, String nazione, Fase fase) {
    String nomeFile() {
      return String.format(
          Locale.ROOT,
          "R%03d_F%03d_%s_%s%s",
          round,
          indice,
          pulito(nazione),
          fase.codice,
          ESTENSIONE);
    }
  }

  private static String pulito(final String nome) {
    return nome.replaceAll("[^A-Za-z0-9-]", "-");
  }

  private static String idPartita(final GameData data) {
    final Object id = data.getProperties().get(PROPRIETA_ID);
    if (id instanceof String s && !s.isBlank()) {
      return s;
    }
    final String nuovo = UUID.randomUUID().toString().substring(0, 8);
    data.getProperties().set(PROPRIETA_ID, nuovo);
    return nuovo;
  }

  /** Deletes the points at or after this one and the rounds older than the ones kept. */
  static void pulisci(final Path cartella, final int round, final int indice) {
    final long chiave = Voce.chiaveDi(round, indice);
    for (final Voce v : voci(cartella)) {
      if (v.chiave() >= chiave || v.round() <= round - ROUND_TENUTI) {
        cancella(v.file());
      }
    }
  }

  /** Keeps the folders of the last games only (the current one always). */
  static void potaPartite(final Path attuale) {
    final Path radice = attuale.getParent();
    try (Stream<Path> cartelle = Files.list(radice)) {
      final List<Path> altre =
          new ArrayList<>(
              cartelle.filter(Files::isDirectory).filter(c -> !c.equals(attuale)).toList());
      altre.sort(Comparator.comparingLong(LineaDelTempo::modificata).reversed());
      for (final Path vecchia :
          altre.subList(Math.min(altre.size(), PARTITE_TENUTE - 1), altre.size())) {
        for (final Voce v : voci(vecchia)) {
          cancella(v.file());
        }
        cancella(vecchia.resolve(SEGNO_SALVATA));
        try (Stream<Path> resto = Files.list(vecchia)) {
          if (resto.findAny().isEmpty()) {
            Files.delete(vecchia);
          }
        }
      }
    } catch (final IOException e) {
      log.warn("[Pro+] Linea del tempo: pulizia delle partite vecchie non riuscita", e);
    }
  }

  private static long modificata(final Path p) {
    try {
      return Files.getLastModifiedTime(p).toMillis();
    } catch (final IOException e) {
      return 0;
    }
  }

  private static void cancella(final Path file) {
    try {
      Files.deleteIfExists(file);
    } catch (final IOException e) {
      log.warn("[Pro+] Linea del tempo: file non cancellato {}", file, e);
    }
  }

  private static final Map<String, String> NAZIONI =
      Map.ofEntries(
          Map.entry("Germans", "Germania"),
          Map.entry("Russians", "Russia"),
          Map.entry("Americans", "USA"),
          Map.entry("British", "Regno Unito"),
          Map.entry("Italians", "Italia"),
          Map.entry("French", "Francia"),
          Map.entry("Japanese", "Giappone"),
          Map.entry("Chinese", "Cina"),
          Map.entry("ANZAC", "ANZAC"));

  static String nomeNazione(final String nome) {
    return NAZIONI.getOrDefault(nome, nome);
  }

  // --- resume after "Torna indietro" (one at a time) -----------------------------------------

  /** Asks to load this save as soon as the current game has ended. */
  public static void richiediRipresa(final Path file) {
    ripresa.set(file);
  }

  /** The save to load after the game that has just ended, if one was asked (read once). */
  public static Optional<Path> prendiRipresa() {
    return Optional.ofNullable(ripresa.getAndSet(null)).filter(Files::exists);
  }

  /** The client registers how to press "Play" once the save is loaded. */
  public static void setAvvioRipresa(@Nullable final Runnable avvio) {
    avvioRipresa = avvio == null ? () -> {} : avvio;
  }

  /** Starts the loaded save (called by the game selector after loading it). */
  public static void avviaRipresa() {
    avvioRipresa.run();
  }
}
