package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The troops with no new target reinforce: off by default, when it is worth it, the factories. */
class RinforzaTesteTest extends AbstractClientSettingTestCase {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private @TempDir Path profile;

  @BeforeEach
  void setUp() {
    System.setProperty(
        games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega.FOLDER_PROPERTY,
        profile.toString());
    for (final String n : List.of("Americans", "British", "Germans")) {
      Stratega.registra(data, player(n));
    }
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(
        games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void offByDefaultInNoBoxAndOnlyWithTheBridgeheads() {
    final StrategaInterruttori s = StrategaInterruttori.RINFORZA_TESTE;
    assertThat(s.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of(s.id())).contains(s);
    assertThat(Stratega.ALLEATI_CONSIGLIATI).doesNotContain(s);
    assertThat(Stratega.ASSE_CONSIGLIATO).doesNotContain(s);
    on("rinforza_teste");
    assertThat(RinforzaTeste.attiva(data, player("Americans"))).isFalse();
    on("tieni_testa,rinforza_teste");
    assertThat(RinforzaTeste.attiva(data, player("Americans"))).isTrue();
    assertThat(RinforzaTeste.attiva(data, player("British"))).isTrue();
    assertThat(RinforzaTeste.attiva(data, player("Germans"))).isFalse();
    assertThat(RegistroDecisioni.MOTIVI)
        .contains("TIENI_TESTA_RINFORZO", "TIENI_TESTA_NESSUN_RINFORZO");
  }

  @Test
  void onlyALostBridgeheadGetsNothing() {
    final RinforzaTeste.Config c = RinforzaTeste.Config.get();
    assertThat(RinforzaTeste.vale(80, 0, 0, c)).isTrue();
    assertThat(RinforzaTeste.vale(100, 30, 30, c)).isTrue();
    assertThat(RinforzaTeste.vale(100, 10, 60, c)).isTrue();
    assertThat(RinforzaTeste.vale(100, 10, 40, c)).isFalse();
  }

  @Test
  void aFactoryTakenThisTurnDoesNotProduce() {
    final GamePlayer us = player("Americans");
    final Territory own = data.getMap().getTerritoryOrThrow("Eastern United States");
    final Territory taken = data.getMap().getTerritoryOrThrow("Normandy Bordeaux");
    RinforzaTeste.inizioTurno(data, us);
    assertThat(RinforzaTeste.produce(data, us, taken)).isTrue();
    on("tieni_testa,rinforza_teste");
    RinforzaTeste.inizioTurno(data, us);
    data.performChange(ChangeFactory.changeOwner(taken, us));
    assertThat(RinforzaTeste.produce(data, us, own)).isTrue();
    assertThat(RinforzaTeste.produce(data, us, taken)).isFalse();
    final ForzaStabile.Config c = ForzaStabile.Config.get();
    assertThat(ForzaStabile.fabbricheFuori(data, us, c)).doesNotContainKey(taken);
    RinforzaTeste.inizioTurno(data, us);
    assertThat(RinforzaTeste.produce(data, us, taken)).isTrue();
  }

  private void on(final String switches) {
    StrategaInterruttori.accendi(data.getProperties(), "Allies", switches);
  }

  private GamePlayer player(final String n) {
    return data.getPlayerList().getPlayerId(n);
  }
}
