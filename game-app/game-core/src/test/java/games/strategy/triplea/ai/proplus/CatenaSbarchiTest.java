package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.triplea.ai.proplus.CatenaSbarchi.Uscita;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Step CATENA DI SBARCHI: the data, the switches off by default and outside the boxes, the pure
 * rules (bonus, score, choice with inertia and forced exits), the saved state.
 */
class CatenaSbarchiTest {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();

  @Test
  void theDataAndTheSwitchesOffByDefault() {
    final CatenaSbarchi.Config c = CatenaSbarchi.Config.get();
    assertThat(c.diDefault()).isFalse();
    assertThat(c.nazioni()).containsExactly("Americans", "British");
    assertThat(c.leggera()).isEqualTo(new CatenaSbarchi.Inerzia(20, 2));
    assertThat(c.forte()).isEqualTo(new CatenaSbarchi.Inerzia(40, 4));
    assertThat(c.tentativiChiusura()).isEqualTo(2);
    assertThat(StrategaInterruttori.CATENA_SBARCHI.predefinito()).isFalse();
    assertThat(StrategaInterruttori.CATENA_FORTE.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of("catena_sbarchi"))
        .contains(StrategaInterruttori.CATENA_SBARCHI);
    assertThat(Stratega.ALLEATI_CONSIGLIATI)
        .doesNotContain(StrategaInterruttori.CATENA_SBARCHI, StrategaInterruttori.CATENA_FORTE);
    final GamePlayer usa = data.getPlayerList().getPlayerId("Americans");
    assertThat(CatenaSbarchi.attiva(data, usa)).isFalse();
    assertThat(RegistroDecisioni.TIPI).contains(CatenaSbarchi.TIPO);
    assertThat(RegistroDecisioni.MOTIVI)
        .contains(
            "CATENA_SCELTA",
            "CATENA_CAMBIO",
            "CATENA_STATO",
            "CATENA_VUOTO",
            "CATENA_SPOLA",
            "CATENA_ACQUISTO");
  }

  @Test
  void theBonusGrowsWithTheNodesUpToTheCap() {
    final CatenaSbarchi.Config c = CatenaSbarchi.Config.get();
    assertThat(CatenaSbarchi.bonus(20, 0, c)).isEqualTo(20);
    assertThat(CatenaSbarchi.bonus(20, 2, c)).isEqualTo(40);
    assertThat(CatenaSbarchi.bonus(40, 5, c)).isEqualTo(60);
  }

  @Test
  void theScoreIsValueTimesWeaknessTimesCloseness() {
    assertThat(CatenaSbarchi.punteggio(100, 50, 50, 1, 10)).isEqualTo(25);
    // the minimum force avoids 0 / 0
    assertThat(CatenaSbarchi.punteggio(100, 0, 0, 0, 10)).isEqualTo(100);
    assertThat(CatenaSbarchi.punteggio(100, 10, 90, 0, 10))
        .isLessThan(CatenaSbarchi.punteggio(100, 90, 10, 0, 10));
  }

  @Test
  void theChoiceKeepsTheSectorWithInertia() {
    final Map<String, Double> s = new LinkedHashMap<>();
    s.put("A", 100.0);
    s.put("B", 115.0);
    // first choice: the best
    assertThat(CatenaSbarchi.scegli(null, s, Uscita.PRIMA_SCELTA, 0, 2, 20)).isEqualTo("B");
    // in the minimum duration the current stays even if worse
    s.put("B", 300.0);
    assertThat(CatenaSbarchi.scegli("A", s, Uscita.NESSUNA, 1, 2, 20)).isEqualTo("A");
    // after it: only if better than the current by the bonus
    s.put("B", 115.0);
    assertThat(CatenaSbarchi.scegli("A", s, Uscita.NESSUNA, 2, 2, 20)).isEqualTo("A");
    s.put("B", 121.0);
    assertThat(CatenaSbarchi.scegli("A", s, Uscita.NESSUNA, 2, 2, 20)).isEqualTo("B");
    // forced exit: the best at once
    s.put("B", 101.0);
    assertThat(CatenaSbarchi.scegli("A", s, Uscita.BASE_PERSA, 1, 2, 20)).isEqualTo("B");
    // the emergency skips the duration, not the bonus
    assertThat(CatenaSbarchi.scegli("A", s, Uscita.EMERGENZA, 1, 2, 20)).isEqualTo("A");
    // a closed sector is not among the scores: another one
    s.remove("A");
    assertThat(CatenaSbarchi.scegli("A", s, Uscita.SETTORE_CHIUSO, 1, 2, 20)).isEqualTo("B");
  }

  @Test
  void theStateIsSavedAndReadBack() {
    final CatenaSbarchi.Stato s = new CatenaSbarchi.Stato();
    s.round = 5;
    s.settore = "Normandy Bordeaux";
    s.base = "United Kingdom";
    s.dalRound = 3;
    s.falliti = 1;
    s.cambi = 2;
    s.vuoto = 4;
    s.sbarchi.add(new String[] {"Norway", "4"});
    s.scrivi(data.getProperties(), "Allies");
    final CatenaSbarchi.Stato r = CatenaSbarchi.Stato.leggi(data.getProperties(), "Allies");
    assertThat(r.json()).isEqualTo(s.json());
    assertThat(CatenaSbarchi.Stato.leggi(data.getProperties(), "Axis").settore).isNull();
  }
}
