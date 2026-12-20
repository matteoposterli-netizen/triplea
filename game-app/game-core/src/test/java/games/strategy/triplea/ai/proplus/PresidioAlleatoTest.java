package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Step PRESIDIO ALLEATO: the data, the switches off by default and in no box, the pure rules (the
 * fewest loads, the exposed unload, the value), the saved state, the measure (Global 1940, same
 * names as Europe 1940).
 */
class PresidioAlleatoTest {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();

  @Test
  void theDataHaveTheValuesAndTheSwitchesAreOffAndInNoBox() {
    final PresidioAlleato.Config c = PresidioAlleato.Config.get();
    assertThat(c.diDefault()).isFalse();
    assertThat(c.nazioni()).containsExactly("Americans", "British");
    assertThat(c.ripresaMassima()).isEqualTo(50);
    assertThat(c.maxBasiTurno()).isEqualTo(2);
    assertThat(c.monitorati()).contains("Gibraltar");
    assertThat(StrategaInterruttori.PRESIDIO_ALLEATO.predefinito()).isFalse();
    assertThat(StrategaInterruttori.PRESIDIO_OMBRA.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of("presidio_alleato"))
        .contains(StrategaInterruttori.PRESIDIO_ALLEATO);
    assertThat(StrategaInterruttori.of("presidio_ombra"))
        .contains(StrategaInterruttori.PRESIDIO_OMBRA);
    // 20/12 Matteo: the lever in "Alleati consigliati" (and so in "Alleati forti"), the shadow in
    // none
    assertThat(Stratega.ALLEATI_CONSIGLIATI).contains(StrategaInterruttori.PRESIDIO_ALLEATO);
    assertThat(Stratega.ALLEATI_CONSIGLIATI).doesNotContain(StrategaInterruttori.PRESIDIO_OMBRA);
    assertThat(Stratega.ALLEATI_FORTI).contains(StrategaInterruttori.PRESIDIO_ALLEATO);
    assertThat(Stratega.ALLEATI_FORTI).doesNotContain(StrategaInterruttori.PRESIDIO_OMBRA);
    final GamePlayer usa = data.getPlayerList().getPlayerId("Americans");
    assertThat(PresidioAlleato.attivo(data, usa)).isFalse();
    // the bookings stay as before (chain off, lever off: none)
    assertThat(CatenaSbarchi.prenotazioniAttive(data, usa)).isFalse();
    assertThat(RegistroDecisioni.TIPI).contains("presidio_alleato");
    assertThat(RegistroDecisioni.MOTIVI)
        .contains("PRESIDIO_TURNO", "PRESIDIO_OMBRA", "PRESIDIO_ESEGUITO");
  }

  @Test
  void theFewestLoadsAreFoundByBisection() {
    // the retake falls by 15 a load from 100: 4 loads reach 40 (<= 50), 3 reach 55
    final List<Integer> asked = new ArrayList<>();
    final int k =
        PresidioAlleato.minimo(
            8,
            n -> {
              asked.add(n);
              return 100 - 15.0 * n;
            },
            50);
    assertThat(k).isEqualTo(4);
    assertThat(asked.size()).isLessThanOrEqualTo(5);
    // not even every load is enough
    assertThat(PresidioAlleato.minimo(3, n -> 90.0, 50)).isEqualTo(-1);
    // one load is enough
    assertThat(PresidioAlleato.minimo(5, n -> 10.0, 50)).isEqualTo(1);
    assertThat(PresidioAlleato.minimo(0, n -> 0.0, 50)).isEqualTo(-1);
  }

  @Test
  void anExposedUnloadIsAllowedOnlyBelowTheBaseValue() {
    // the escort is enough
    assertThat(PresidioAlleato.scaricoAmmesso(30, 40, 50, 5)).isTrue();
    // not enough: expected loss 14 against a base of 10 PU -> no; against 20 -> yes
    assertThat(PresidioAlleato.scaricoAmmesso(70, 40, 14, 10)).isFalse();
    assertThat(PresidioAlleato.scaricoAmmesso(70, 40, 14, 20)).isTrue();
  }

  @Test
  void theValueAddsObjectivesProductionAndCity() {
    assertThat(PresidioAlleato.valore(5, 1, false, 5)).isEqualTo(6);
    assertThat(PresidioAlleato.valore(0, 2, true, 5)).isEqualTo(7);
    assertThat(PresidioAlleato.valore(-3, 0, false, 5)).isEqualTo(0);
  }

  @Test
  void theStateIsSavedInTheGame() {
    final PresidioAlleato.Stato s = new PresidioAlleato.Stato();
    s.turni = 3;
    s.turniConBase = 1;
    s.eseguiti = 1;
    s.unitaSbarcate = 4;
    s.presidi.add(new PresidioAlleato.Presidio("Gibraltar", List.of("a", "b"), 5));
    s.scrivi(data.getProperties(), "Americans");
    final PresidioAlleato.Stato r = PresidioAlleato.Stato.leggi(data.getProperties(), "Americans");
    assertThat(r.turni).isEqualTo(3);
    assertThat(r.unitaSbarcate).isEqualTo(4);
    assertThat(r.presidi)
        .containsExactly(new PresidioAlleato.Presidio("Gibraltar", List.of("a", "b"), 5));
    final JsonObject snap = PresidioAlleato.istantanea(data);
    assertThat(snap.getAsJsonObject("proprietari").get("Gibraltar").getAsString())
        .isEqualTo("British");
    assertThat(snap.getAsJsonObject("Americans").get("turni").getAsInt()).isEqualTo(3);
    assertThat(snap.getAsJsonObject("Americans").has("presidi")).isFalse();
    assertThat(snap.getAsJsonObject("Americans").get("unita_lontane").getAsInt())
        .isGreaterThanOrEqualTo(0);
    data.getProperties().set(PresidioAlleato.KEY + "Americans", (java.io.Serializable) null);
  }
}
