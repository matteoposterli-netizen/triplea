package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.triplea.ai.proplus.CatenaSbarchi.Uscita;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Step CATENA DI SBARCHI (catena 2 e 3): the data, the switches off by default and outside the
 * boxes, the pure rules (score, progress, rounds without progress, choice, reinforcing nations),
 * the saved state.
 */
class CatenaSbarchiTest {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();

  @Test
  void theDataAndTheSwitchesOffByDefault() {
    final CatenaSbarchi.Config c = CatenaSbarchi.Config.get();
    assertThat(c.diDefault()).isFalse();
    assertThat(c.nazioni()).containsExactly("Americans", "British");
    assertThat(c.sogliaNodi()).isEqualTo(50);
    assertThat(c.sogliaNodiVariante()).isEqualTo(33);
    assertThat(c.roundSenzaProgresso()).isEqualTo(2);
    assertThat(c.roundInizioConteggio()).isEqualTo(4);
    assertThat(c.distanzaSettore()).isEqualTo(1);
    assertThat(c.truppeMaxTurno()).isZero();
    assertThat(StrategaInterruttori.CATENA_SBARCHI.predefinito()).isFalse();
    assertThat(StrategaInterruttori.CATENA_NODI_33.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of("catena_nodi33"))
        .contains(StrategaInterruttori.CATENA_NODI_33);
    assertThat(Stratega.ALLEATI_CONSIGLIATI)
        .doesNotContain(StrategaInterruttori.CATENA_SBARCHI, StrategaInterruttori.CATENA_NODI_33);
    final GamePlayer usa = data.getPlayerList().getPlayerId("Americans");
    assertThat(CatenaSbarchi.attiva(data, usa)).isFalse();
    assertThat(CatenaSbarchi.unitaPrenotate(data, usa)).isEmpty();
    assertThat(RegistroDecisioni.TIPI).contains(CatenaSbarchi.TIPO);
    assertThat(RegistroDecisioni.MOTIVI)
        .contains(
            "CATENA_SCELTA",
            "CATENA_CAMBIO",
            "CATENA_STATO",
            "CATENA_AMMASSO",
            "CATENA_SPOLA",
            "CATENA_ACQUISTO",
            "CATENA_PRENOTAZIONE",
            "CATENA_PRENOTAZIONE_ESITO",
            "CATENA_RINFORZO",
            "CATENA_RINFORZO_QUADRO");
    // catena 3
    assertThat(c.riduzioneMinimaRinforzo()).isEqualTo(20);
    assertThat(c.roundMaxAttesaAvvio()).isEqualTo(4);
    assertThat(c.primoRound("British")).isEqualTo(4);
    assertThat(c.primoRound("Americans")).isEqualTo(1);
  }

  @Test
  void theCountStartsOnlyOnceTheChainHasStarted() {
    // started (first landing) in round 6: counted from round 7
    assertThat(CatenaSbarchi.inizioConteggio(4, 6, 3, 4)).isEqualTo(7);
    // never started: at the latest 4 rounds after the choice (not before the base round)
    assertThat(CatenaSbarchi.inizioConteggio(4, -1, 1, 4)).isEqualTo(8);
    assertThat(CatenaSbarchi.inizioConteggio(4, -1, 6, 4)).isEqualTo(10);
    // never below the base round
    assertThat(CatenaSbarchi.inizioConteggio(4, 1, 1, 4)).isEqualTo(4);
    // no sector yet: never
    assertThat(CatenaSbarchi.inizioConteggio(4, -1, -1, 4)).isEqualTo(Integer.MAX_VALUE);
  }

  @Test
  void theScoreIsValueTimesWeaknessTimesCloseness() {
    assertThat(CatenaSbarchi.punteggio(100, 50, 50, 1, 10)).isEqualTo(25);
    assertThat(CatenaSbarchi.punteggio(100, 0, 0, 0, 10)).isEqualTo(100);
    assertThat(CatenaSbarchi.punteggio(100, 10, 90, 0, 10))
        .isLessThan(CatenaSbarchi.punteggio(100, 90, 10, 0, 10));
  }

  @Test
  void progressIsMoreNodesOrMoreForce() {
    assertThat(CatenaSbarchi.progresso(2, 1, 10, 10, 1)).isTrue();
    assertThat(CatenaSbarchi.progresso(1, 1, 12, 10, 1)).isTrue();
    assertThat(CatenaSbarchi.progresso(1, 1, 10.5, 10, 1)).isFalse();
    assertThat(CatenaSbarchi.progresso(0, 1, 5, 10, 1)).isFalse();
  }

  @Test
  void roundsWithoutProgressCountOnlyFromTheStartRound() {
    // before round 4 (the UK alone) nothing is counted
    assertThat(CatenaSbarchi.senzaProgresso(0, false, 2, 4)).isZero();
    assertThat(CatenaSbarchi.senzaProgresso(0, false, 4, 4)).isEqualTo(1);
    assertThat(CatenaSbarchi.senzaProgresso(1, false, 5, 4)).isEqualTo(2);
    assertThat(CatenaSbarchi.senzaProgresso(1, true, 5, 4)).isZero();
  }

  @Test
  void theSectorIsKeptUnlessAForcedExit() {
    final Map<String, Double> s = new LinkedHashMap<>();
    s.put("A", 100.0);
    s.put("B", 300.0);
    assertThat(CatenaSbarchi.scegli(null, s, Uscita.PRIMA_SCELTA)).isEqualTo("B");
    assertThat(CatenaSbarchi.scegli("A", s, Uscita.NESSUNA)).isEqualTo("A");
    assertThat(CatenaSbarchi.scegli("A", s, Uscita.BASE_PERSA)).isEqualTo("B");
    s.remove("B");
    s.put("C", 50.0);
    s.remove("A");
    assertThat(CatenaSbarchi.scegli("A", s, Uscita.SETTORE_CHIUSO)).isEqualTo("C");
    assertThat(CatenaSbarchi.scegli("A", Map.of(), Uscita.NESSUNA)).isEqualTo("A");
  }

  @Test
  void theReinforcingNationsMoveBetweenTheMoverAndTheAttacker() {
    final List<String> order =
        List.of("Germans", "Russians", "Americans", "British", "Italians", "French");
    final Set<String> allies = Set.of("Russians", "Americans", "British", "French");
    // a German counterattack on a US node: the UK and France move before it
    assertThat(CatenaSbarchi.primaDelContrattacco(order, "Americans", "Germans", allies::contains))
        .containsExactly("British", "French");
    // an Italian counterattack: only the UK
    assertThat(CatenaSbarchi.primaDelContrattacco(order, "Americans", "Italians", allies::contains))
        .containsExactly("British");
    // a node of the UK attacked by Germany: France
    assertThat(CatenaSbarchi.primaDelContrattacco(order, "British", "Germans", allies::contains))
        .containsExactly("French");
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
    s.senzaProgresso = 1;
    s.ultimiNodi = 2;
    s.ultimaForza = 17.5;
    s.prenotate = 4;
    s.arrivate = 3;
    s.avviatoDal = 4;
    s.sbarchi.add(new String[] {"Norway", "4"});
    s.prenotazioni.add(
        new CatenaSbarchi.Prenotazione("Norway", "British", List.of("a", "b"), 5, "Americans"));
    s.scrivi(data.getProperties(), "Allies");
    final CatenaSbarchi.Stato r = CatenaSbarchi.Stato.leggi(data.getProperties(), "Allies");
    assertThat(r.json()).isEqualTo(s.json());
    assertThat(CatenaSbarchi.Stato.leggi(data.getProperties(), "Axis").settore).isNull();
  }
}
