package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.ai.pro.ProWarDecision;
import games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Step P16: the data, all off = nothing acts, the pure rules, the share of the autoplay and the war
 * ban (Global 1940, same names as Europe 1940): no German or Italian war on Russia before round 3,
 * lapsed when Russia is already at war or London falls.
 */
class LeveP16Test extends AbstractClientSettingTestCase {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private @TempDir Path profile;

  @BeforeEach
  void setUp() {
    System.setProperty(ProfiloStratega.FOLDER_PROPERTY, profile.toString());
    for (final String n : List.of("Americans", "British", "Russians", "Germans", "Italians")) {
      Stratega.registra(data, player(n));
    }
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void theDataHaveTheValuesTheSwitchesAreOffAndNoNameIsInTheCode() throws Exception {
    final LeveP16.Config c = LeveP16.Config.get();
    assertThat(c.germania()).isEqualTo("Germans");
    assertThat(c.russia()).isEqualTo("Russians");
    assertThat(c.capitaleRussa()).isEqualTo("Russia");
    assertThat(c.quota()).isEqualTo(70);
    assertThat(c.carro()).isEqualTo("armour");
    assertThat(c.meccanizzata()).isEqualTo("mech_infantry");
    assertThat(c.meccanizzatePerCarro()).isEqualTo(2);
    assertThat(c.territoriMinaccia()).containsExactly("Germany", "Western Germany", "France");
    assertThat(c.sogliaMinaccia()).isEqualTo(40);
    assertThat(c.dalRound()).isEqualTo(3);
    for (final StrategaInterruttori s : LeveP16.LEVE) {
      assertThat(s.predefinito()).as(s.id()).isFalse();
      assertThat(StrategaInterruttori.of(s.id())).contains(s);
      // step P16b: both levers are part of "Asse consigliato"
      assertThat(Stratega.ASSE_CONSIGLIATO).contains(s);
    }
    for (final String file : List.of("LeveP16", "GermaniaVeloce")) {
      final String src =
          Files.readString(
              Path.of("src/main/java/games/strategy/triplea/ai/proplus/" + file + ".java"),
              StandardCharsets.UTF_8);
      for (final String word :
          List.of(
              "\"Germans\"",
              "\"Italians\"",
              "\"Russians\"",
              "\"Russia\"",
              "\"Germany\"",
              "\"France\"",
              "\"armour\"",
              "\"mech_infantry\"")) {
        assertThat(src).as(file + " contiene " + word).doesNotContain(word);
      }
    }
  }

  @Test
  void allOffNothingActs() {
    StrategaInterruttori.accendi(data.getProperties(), "Axis", "impegno,assedio");
    round(2, "Germans");
    for (final String n : List.of("Germans", "Italians", "Russians", "British")) {
      assertThat(GermaniaVeloce.attivo(data, player(n))).as(n).isFalse();
      assertThat(LeveP16.guerra(data, player(n), player("Russians"))).as(n).isEmpty();
    }
    assertThat(LeveP16.righe(data, LeveP16.TIPO_GUERRA)).isEmpty();
    assertThat(LeveP16.righe(data, LeveP16.TIPO_VELOCE)).isEmpty();
  }

  @Test
  void thePureRulesAndTheShare() {
    assertThat(LeveP16.prossimoCarro(0, 0, 2)).isTrue();
    assertThat(LeveP16.prossimoCarro(1, 0, 2)).isFalse();
    assertThat(LeveP16.prossimoCarro(1, 1, 2)).isFalse();
    assertThat(LeveP16.prossimoCarro(1, 2, 2)).isTrue();
    assertThat(LeveP16.quotaRaggiunta(70, 100, 70)).isTrue();
    assertThat(LeveP16.quotaRaggiunta(69, 100, 70)).isFalse();
    assertThat(LeveP16.quotaRaggiunta(0, 0, 90)).isTrue();
    assertThat(LeveP16.minacciata(40, 40)).isTrue();
    assertThat(LeveP16.minacciata(39.9, 40)).isFalse();
    assertThat(LeveP16.vietataPura(true, 2, 3, false, false)).isTrue();
    assertThat(LeveP16.vietataPura(true, 3, 3, false, false)).isFalse();
    assertThat(LeveP16.vietataPura(false, 5, 3, false, false)).isTrue();
    assertThat(LeveP16.vietataPura(false, 2, 3, true, false)).isFalse();
    assertThat(LeveP16.vietataPura(true, 1, 3, false, true)).isFalse();
    assertThat(LeveP16.quota(data.getProperties(), "Axis")).isEqualTo(70);
    LeveP16.setQuota(data.getProperties(), "Axis", 90.0);
    assertThat(LeveP16.quota(data.getProperties(), "Axis")).isEqualTo(90);
  }

  @Test
  void theWarOnRussiaIsForbiddenBeforeRoundThreeAndItalyFollows() {
    StrategaInterruttori.accendi(data.getProperties(), "Axis", "impegno,assedio,guerra_russia_r3");
    final GamePlayer ru = player("Russians");
    round(2, "Germans");
    assertThat(LeveP16.guerra(data, player("Germans"), ru).map(ProWarDecision::kind))
        .contains(ProWarDecision.Kind.FORBIDDEN);
    assertThat(LeveP16.guerra(data, player("Germans"), player("British"))).isEmpty();
    assertThat(LeveP16.guerra(data, player("Italians"), ru).map(ProWarDecision::kind))
        .contains(ProWarDecision.Kind.FORBIDDEN);
    assertThat(GermaniaVeloce.attivo(data, player("Germans"))).isFalse();
    round(3, "Germans");
    assertThat(LeveP16.guerra(data, player("Germans"), ru)).isEmpty();
    // Italy still follows Germany while Germany is not at war with Russia
    assertThat(LeveP16.guerra(data, player("Italians"), ru)).isPresent();
    assertThat(code(LeveP16.TIPO_GUERRA, "P16_GUERRA_VIETATA")).isNotNull();
  }

  @Test
  void theBanLapsesWhenRussiaIsAtWarOrLondonFalls() {
    StrategaInterruttori.accendi(data.getProperties(), "Axis", "guerra_russia_r3");
    round(2, "Germans");
    final Territory london = data.getMap().getTerritoryOrNull("United Kingdom");
    data.performChange(ChangeFactory.changeOwner(london, player("Germans")));
    assertThat(LeveP16.guerra(data, player("Germans"), player("Russians"))).isEmpty();
    final JsonObject p = code(LeveP16.TIPO_GUERRA, "P16_GUERRA_DECADUTA");
    assertThat(p).isNotNull();
    assertThat(p.get("motivo").getAsString()).isEqualTo("londra_caduta");
  }

  @Test
  void germaniaVeloceActsOnlyForGermanyWhileMoscowIsRussian() {
    StrategaInterruttori.accendi(data.getProperties(), "Axis", "impegno,assedio,germania_veloce");
    assertThat(GermaniaVeloce.attivo(data, player("Germans"))).isTrue();
    assertThat(GermaniaVeloce.attivo(data, player("Italians"))).isFalse();
    final Territory moscow = data.getMap().getTerritoryOrNull("Russia");
    data.performChange(ChangeFactory.changeOwner(moscow, player("Germans")));
    assertThat(GermaniaVeloce.attivo(data, player("Germans"))).isFalse();
  }

  private JsonObject code(final String type, final String code) {
    for (final JsonObject o : LeveP16.righe(data, type)) {
      if (code.equals(o.get("scelta").getAsString())) {
        return o.getAsJsonObject("parametri");
      }
    }
    return null;
  }

  private void round(final int round, final String nation) {
    data.getSequence().setRoundAndStep(round, "Politics", player(nation));
  }

  private GamePlayer player(final String name) {
    return data.getPlayerList().getPlayerId(name);
  }
}
