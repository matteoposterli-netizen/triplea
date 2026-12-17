package org.triplea.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GameStep;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class LineaDelTempoTest {
  @TempDir Path radice;

  @Test
  void fasiDaiNomiDegliStep() {
    assertThat(LineaDelTempo.fase("germansPurchase")).contains(LineaDelTempo.Fase.ACQUISTO);
    assertThat(LineaDelTempo.fase("germansCombatMove")).contains(LineaDelTempo.Fase.COMBATTIMENTO);
    assertThat(LineaDelTempo.fase("germansNonCombatMove"))
        .contains(LineaDelTempo.Fase.NON_COMBATTIMENTO);
    assertThat(LineaDelTempo.fase("germansBattle")).contains(LineaDelTempo.Fase.BATTAGLIE);
    assertThat(LineaDelTempo.fase("germansPlace")).contains(LineaDelTempo.Fase.PIAZZAMENTO);
    assertThat(LineaDelTempo.fase("germansAirborneCombatMove")).isEmpty();
    assertThat(LineaDelTempo.fase("germansPolitics")).isEmpty();
    assertThat(LineaDelTempo.fase("germansEndTurn")).isEmpty();
  }

  @Test
  void nomeDelFileLettoIndietro() {
    final var punto = new LineaDelTempo.Punto(5, 17, "Germans", LineaDelTempo.Fase.COMBATTIMENTO);
    final Path file = radice.resolve(punto.nomeFile());
    assertThat(file.getFileName().toString()).isEqualTo("R005_F017_Germans_combattimento.tsvg");
    final var voce = LineaDelTempo.leggi(file).orElseThrow();
    assertThat(voce.round()).isEqualTo(5);
    assertThat(voce.indice()).isEqualTo(17);
    assertThat(voce.etichetta()).isEqualTo("Round 5 · Germania · Movimento di combattimento");
    assertThat(LineaDelTempo.leggi(radice.resolve("autosave_round_odd.tsvg"))).isEmpty();
  }

  @Test
  void pulisceIlFuturoEIRoundVecchi() throws IOException {
    for (final String nome :
        List.of(
            "R002_F010_Germans_inizio_turno.tsvg",
            "R003_F010_Germans_inizio_turno.tsvg",
            "R005_F010_Germans_inizio_turno.tsvg",
            "R005_F015_Germans_battaglie.tsvg",
            "R005_F020_Russians_inizio_turno.tsvg",
            "R006_F003_Germans_inizio_turno.tsvg")) {
      Files.writeString(radice.resolve(nome), "x");
    }
    // writing round 5 step 15 again: 15 and later go, rounds <= 2 go (3 rounds kept: 3, 4, 5)
    LineaDelTempo.pulisci(radice, 5, 15);
    assertThat(LineaDelTempo.voci(radice))
        .extracting(v -> v.file().getFileName().toString())
        .containsExactly(
            "R005_F010_Germans_inizio_turno.tsvg", "R003_F010_Germans_inizio_turno.tsvg");
  }

  @Test
  void tieneSoloLeUltimePartite() throws IOException {
    final List<Path> cartelle = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      final Path c = Files.createDirectory(radice.resolve("partita" + i));
      Files.writeString(c.resolve("R001_F001_Germans_inizio_turno.tsvg"), "x");
      Files.setLastModifiedTime(
          c, java.nio.file.attribute.FileTime.fromMillis(1_000_000L * (i + 1)));
      cartelle.add(c);
    }
    // the current game is the oldest one: it is kept anyway, with the 2 most recent others
    LineaDelTempo.potaPartite(cartelle.get(0));
    assertThat(cartelle.get(0)).exists();
    assertThat(cartelle.get(4)).exists();
    assertThat(cartelle.get(3)).exists();
    assertThat(cartelle.get(2)).doesNotExist();
    assertThat(cartelle.get(1)).doesNotExist();
  }

  @Test
  void puntiDiUnGiocatoreUmanoEDiUnaAi() {
    final GameData data = TestMapGameData.REVISED.getGameData();
    final var sequence = data.getSequence();
    final List<String> umano = new ArrayList<>();
    for (int i = 0; i < sequence.size(); i++) {
      final GameStep step = sequence.getStep(i);
      if (step.getPlayerId() == null || !"Germans".equals(step.getPlayerId().getName())) {
        continue;
      }
      sequence.setRoundAndStep(1, step.getDisplayName(), step.getPlayerId());
      final Optional<LineaDelTempo.Punto> punto = LineaDelTempo.punto(data);
      punto.ifPresent(p -> umano.add(step.getName() + "=" + p.fase()));
    }
    assertThat(umano)
        .contains(
            "germanPurchase=ACQUISTO",
            "germanCombatMove=COMBATTIMENTO",
            "germanBattle=BATTAGLIE",
            "germanNonCombatMove=NON_COMBATTIMENTO",
            "germanPlace=PIAZZAMENTO");
    // the first German step is a point (start of turn or one of the phases)
    assertThat(umano).isNotEmpty();
  }

  @Test
  void allaChiusuraSenzaSalvataggioCancellaTutto() throws IOException {
    final Path cartella = Files.createDirectory(radice.resolve("partita"));
    Files.writeString(cartella.resolve("R002_F010_Germans_inizio_turno.tsvg"), "x");
    Files.writeString(cartella.resolve("R003_F010_Germans_acquisto.tsvg"), "x");
    LineaDelTempo.chiudi(cartella);
    assertThat(cartella).doesNotExist();
  }

  @Test
  void allaChiusuraConSalvataggioTieneLUltimoRound() throws IOException {
    final Path cartella = Files.createDirectory(radice.resolve("partita"));
    Files.writeString(cartella.resolve(LineaDelTempo.SEGNO_SALVATA), "");
    Files.writeString(cartella.resolve("R002_F010_Germans_inizio_turno.tsvg"), "x");
    Files.writeString(cartella.resolve("R003_F010_Germans_inizio_turno.tsvg"), "x");
    Files.writeString(cartella.resolve("R003_F013_Germans_acquisto.tsvg"), "x");
    LineaDelTempo.chiudi(cartella);
    assertThat(LineaDelTempo.voci(cartella))
        .extracting(LineaDelTempo.Voce::round)
        .containsExactly(3, 3);
  }

  @Test
  void segnaIlSalvataggioEDistingueIPuntiDallaLinea() {
    final GameData data = TestMapGameData.REVISED.getGameData();
    assertThat(LineaDelTempo.daSalvataggioUtente(data)).isFalse();
    data.setSaveGameFileName("mia partita.tsvg");
    assertThat(LineaDelTempo.daSalvataggioUtente(data)).isTrue();
    data.setSaveGameFileName("R003_F013_Germans_acquisto.tsvg");
    assertThat(LineaDelTempo.daSalvataggioUtente(data)).isFalse();
    final var linea = new LineaDelTempo(radice);
    linea.segnaSalvataggio(data);
    final String id = (String) data.getProperties().get(LineaDelTempo.PROPRIETA_ID);
    assertThat(radice.resolve(id).resolve(LineaDelTempo.SEGNO_SALVATA)).exists();
  }
}
