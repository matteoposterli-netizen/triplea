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
  void offByDefaultInTheAlliesBoxAndOnlyWithTheBridgeheads() {
    final StrategaInterruttori s = StrategaInterruttori.RINFORZA_TESTE;
    assertThat(s.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of(s.id())).contains(s);
    assertThat(Stratega.ALLEATI_CONSIGLIATI).contains(s);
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
    assertThat(RinforzaTeste.vale(50, 0, c)).isTrue();
    assertThat(RinforzaTeste.vale(100, 75, c)).isTrue();
    assertThat(RinforzaTeste.vale(80, 60, c)).isFalse();
    assertThat(RinforzaTeste.vale(100, 30, c)).isFalse();
  }

  @Test
  void theTroopsGoWhereTheyHoldBest() {
    final Territory a = data.getMap().getTerritoryOrThrow("Normandy Bordeaux");
    final Territory b = data.getMap().getTerritoryOrThrow("Holland Belgium");
    final Territory d = data.getMap().getTerritoryOrThrow("Southern France");
    final var lost = new RinforzaTeste.Tenuta(a, 100, 40, 200);
    final var dear = new RinforzaTeste.Tenuta(b, 100, 90, 50);
    final var held = new RinforzaTeste.Tenuta(d, 20, 70, 30);
    assertThat(RinforzaTeste.ordine(java.util.List.of(lost, dear, held)))
        .containsExactly(held, dear, lost);
  }

  @Test
  void theGuardOfAPlaceLeftDoesNotBoard() {
    final var state = new SbarcoConcentrato.Stato();
    final var infantry =
        data.getUnitTypeList().getUnitTypeOrThrow("infantry").create(2, player("British"));
    state.rete.guardie.add(infantry.get(0).getId().toString());
    assertThat(RinforzaTeste.tenuta(infantry.get(0), state)).isTrue();
    assertThat(RinforzaTeste.tenuta(infantry.get(1), state)).isFalse();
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
