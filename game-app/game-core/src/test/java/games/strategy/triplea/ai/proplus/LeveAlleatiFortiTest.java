package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Step ALLEATI FORTI: the data, all off = nothing acts, the pure rules of the two levers, the box
 * "Alleati forti" (Global 1940, same names as Europe 1940).
 */
class LeveAlleatiFortiTest extends AbstractClientSettingTestCase {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private @TempDir Path profile;

  @BeforeEach
  void setUp() {
    System.setProperty(ProfiloStratega.FOLDER_PROPERTY, profile.toString());
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void theDataHaveTheValuesTheSwitchesAreOffAndNoNameIsInTheCode() throws Exception {
    final LeveAlleatiForti.Config c = LeveAlleatiForti.Config.get();
    assertThat(c.bombNazioni()).containsOnlyKeys("Americans", "British");
    assertThat(c.bombNazioni().get("Americans").minimi()).isEqualTo(4);
    assertThat(c.bersagli()).containsExactly("Western Germany", "Germany");
    assertThat(c.bombTipo()).isEqualTo("bomber");
    assertThat(c.incursioniDalRound()).isEqualTo(5);
    assertThat(c.fortezzaNazione()).isEqualTo("Russians");
    assertThat(c.fortezza()).isEqualTo("Novgorod");
    assertThat(c.obiettivoUnita()).isEqualTo(30);
    for (final StrategaInterruttori s : LeveAlleatiForti.LEVE) {
      assertThat(s.predefinito()).as(s.id()).isFalse();
      assertThat(StrategaInterruttori.of(s.id())).contains(s);
      assertThat(Stratega.ALLEATI_FORTI).contains(s);
    }
    // 14/12: the bombing joins "Alleati consigliati", the fortress stays out
    assertThat(Stratega.ALLEATI_CONSIGLIATI).contains(StrategaInterruttori.BOMBARDAMENTO_GERMANIA);
    assertThat(Stratega.ALLEATI_CONSIGLIATI)
        .doesNotContain(StrategaInterruttori.LENINGRADO_FORTEZZA);
    assertThat(Stratega.ALLEATI_FORTI).containsAll(Stratega.ALLEATI_CONSIGLIATI);
    assertThat(Stratega.ALLEATI_FORTI).hasSize(Stratega.ALLEATI_CONSIGLIATI.size() + 1);
    for (final String file :
        List.of("LeveAlleatiForti", "BombardamentoGermania", "LeningradoFortezza")) {
      final String src =
          Files.readString(
              Path.of("src/main/java/games/strategy/triplea/ai/proplus/" + file + ".java"),
              StandardCharsets.UTF_8);
      for (final String word :
          List.of(
              "\"Germans\"",
              "\"Russians\"",
              "\"Americans\"",
              "\"British\"",
              "\"Germany\"",
              "\"Western Germany\"",
              "\"Novgorod\"",
              "\"bomber\"")) {
        assertThat(src).as(file + " contiene " + word).doesNotContain(word);
      }
    }
  }

  @Test
  void allOffNothingActs() {
    // 14/12: the bombing is in "Alleati consigliati": with that box off nothing acts
    for (final String n : List.of("Americans", "British", "Russians", "Germans")) {
      Stratega.registraEuropa1940(data, player(n), false, true);
    }
    for (final String n : List.of("Americans", "British", "Russians", "Germans")) {
      assertThat(BombardamentoGermania.attivo(data, player(n))).as(n).isFalse();
      assertThat(LeningradoFortezza.attivo(data, player(n))).as(n).isFalse();
    }
    assertThat(LeveAlleatiForti.righe(data, LeveAlleatiForti.TIPO_BOMBARDAMENTO)).isEmpty();
    assertThat(LeveAlleatiForti.righe(data, LeveAlleatiForti.TIPO_FORTEZZA)).isEmpty();
  }

  @Test
  void alleatiConsigliatiTurnOnTheBombingButNotTheFortress() {
    for (final String n : List.of("Americans", "British", "Russians", "Germans")) {
      Stratega.registraEuropa1940(data, player(n), true, true);
    }
    assertThat(BombardamentoGermania.attivo(data, player("Americans"))).isTrue();
    assertThat(BombardamentoGermania.attivo(data, player("British"))).isTrue();
    assertThat(LeningradoFortezza.attivo(data, player("Russians"))).isFalse();
  }

  @Test
  void theBoxTurnsOnBothLeversOnlyForTheirNations() {
    for (final String n : List.of("Americans", "British", "Russians", "Germans")) {
      Stratega.registraEuropa1940(data, player(n), false, false, true);
    }
    assertThat(BombardamentoGermania.attivo(data, player("Americans"))).isTrue();
    assertThat(BombardamentoGermania.attivo(data, player("British"))).isTrue();
    assertThat(BombardamentoGermania.attivo(data, player("Russians"))).isFalse();
    assertThat(LeningradoFortezza.attivo(data, player("Russians"))).isTrue();
    assertThat(LeningradoFortezza.attivo(data, player("Americans"))).isFalse();
    assertThat(BombardamentoGermania.attivo(data, player("Germans"))).isFalse();
    assertThat(LeningradoFortezza.attivo(data, player("Germans"))).isFalse();
  }

  @Test
  void thePureRules() {
    assertThat(BombardamentoGermania.incursioni(4, 5, true)).isFalse();
    assertThat(BombardamentoGermania.incursioni(5, 5, false)).isFalse();
    assertThat(BombardamentoGermania.incursioni(5, 5, true)).isTrue();
    assertThat(BombardamentoGermania.daComprare(2, 3, 0, 4, 2)).isZero();
    assertThat(BombardamentoGermania.daComprare(3, 3, 0, 4, 2)).isEqualTo(2);
    assertThat(BombardamentoGermania.daComprare(3, 3, 3, 4, 2)).isEqualTo(1);
    assertThat(BombardamentoGermania.daComprare(6, 3, 4, 4, 2)).isZero();
    // two targets with 20 capacity, the second already damaged to 4 left
    assertThat(
            BombardamentoGermania.ripartisci(
                List.of(Set.of(0, 1), Set.of(0, 1), Set.of(1), Set.of(1)),
                new int[] {20, 4},
                5.5,
                3))
        .containsExactly(0, 0, 1, -1);
    assertThat(LeningradoFortezza.finestra(3, 1, 5, true)).isTrue();
    assertThat(LeningradoFortezza.finestra(6, 1, 5, true)).isFalse();
    assertThat(LeningradoFortezza.finestra(3, 1, 5, false)).isFalse();
    assertThat(LeningradoFortezza.isolato(20, 20, 1.0)).isTrue();
    assertThat(LeningradoFortezza.isolato(20, 21, 1.0)).isFalse();
    assertThat(LeningradoFortezza.isolato(0, 0, 1.0)).isFalse();
    assertThat(LeningradoFortezza.ritirata(70, 70)).isTrue();
    assertThat(LeningradoFortezza.ritirata(69.9, 70)).isFalse();
    assertThat(LeveAlleatiForti.Config.get().sogliaRitirata()).isEqualTo(70);
  }

  private GamePlayer player(final String name) {
    return data.getPlayerList().getPlayerId(name);
  }
}
