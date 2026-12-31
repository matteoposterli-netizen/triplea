package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The corrections of the real game of 31/12: off by default, and their rules. */
class PartitaVeraTest extends AbstractClientSettingTestCase {
  private static final Map<String, Integer> COSTS =
      Map.of("infantry", 3, "armour", 6, "destroyer", 8);

  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private @TempDir Path profile;

  @BeforeEach
  void setUp() {
    System.setProperty(
        games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega.FOLDER_PROPERTY,
        profile.toString());
    for (final String n : List.of("Americans", "British", "Germans", "Russians")) {
      Stratega.registra(data, player(n));
    }
    data.performChange(
        ChangeFactory.relationshipChange(
            player("Americans"),
            player("Italians"),
            data.getRelationshipTracker()
                .getRelationshipType(player("Americans"), player("Italians")),
            data.getRelationshipTypeList().getDefaultWarRelationship()));
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(
        games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void allOffByDefault() {
    for (final StrategaInterruttori s :
        List.of(
            StrategaInterruttori.DIFESA_CASA_USA,
            StrategaInterruttori.SCORTA_CARICHI,
            StrategaInterruttori.SPOLA_NAVI_COMPRATE,
            StrategaInterruttori.LENINGRADO)) {
      assertThat(s.predefinito()).isFalse();
      assertThat(StrategaInterruttori.of(s.id())).contains(s);
    }
    assertThat(CasaUsa.attiva(data, player("Americans"))).isFalse();
    assertThat(Leningrado.attiva(data, player("Russians"))).isFalse();
    assertThat(SbarcoComune.caricatiPrima(data, player("British"))).isFalse();
  }

  @Test
  void theHomeAsksForTroopsOnlyWithEnemiesNear() {
    on("forza_stabile_usa,difesa_casa_usa");
    final GamePlayer us = player("Americans");
    assertThat(CasaUsa.attiva(data, us)).isTrue();
    assertThat(CasaUsa.nemici(data, us)).isEmpty();
    assertThat(CasaUsa.fanterie(data, us, COSTS, 60)).isZero();
    assertThat(CasaUsa.ferme(data, us)).isEmpty();
    final Territory home = data.getMap().getTerritoryOrThrow("Central United States");
    final Territory next =
        data
            .getMap()
            .getNeighbors(home, games.strategy.triplea.delegate.Matches.territoryIsLand())
            .stream()
            .filter(t -> !t.getName().contains("United States"))
            .findFirst()
            .orElseThrow();
    data.performChange(ChangeFactory.addUnits(next, unit("armour", 20, "Italians")));
    assertThat(CasaUsa.nemici(data, us)).hasSize(20);
    assertThat(CasaUsa.fanterie(data, us, COSTS, 60)).isEqualTo(10);
    assertThat(CasaUsa.fanterie(data, us, COSTS, 7)).isEqualTo(2);
    assertThat(CasaUsa.ferme(data, us)).isNotEmpty();
    // far enemies are nobody's business
    assertThat(CasaUsa.casa(data, home)).isTrue();
    assertThat(CasaUsa.casa(data, next)).isFalse();
  }

  @Test
  void theHomeRulesArePure() {
    assertThat(CasaUsa.manca(0, 0, 1.5)).isZero();
    assertThat(CasaUsa.manca(10, 9, 1.5)).isEqualTo(6);
    assertThat(CasaUsa.manca(10, 30, 1.5)).isZero();
    assertThat(CasaUsa.quante(7, 3, 60, 10)).isEqualTo(3);
    assertThat(CasaUsa.Config.get().sogliaVittoria())
        .isLessThan(AttacchiConcentrati.Config.get().sogliaVittoria());
  }

  @Test
  void leningradoIsAtRiskOnlyWithEnemiesNear() {
    assertThat(Leningrado.minacciata(0, 0, 0.7)).isFalse();
    assertThat(Leningrado.minacciata(60, 90, 0.7)).isFalse();
    assertThat(Leningrado.minacciata(63, 90, 0.7)).isTrue();
    final Leningrado.Config c = Leningrado.Config.get();
    final Territory city = data.getMap().getTerritoryOrThrow(c.citta());
    c.sacca().forEach(n -> assertThat(data.getMap().getTerritoryOrNull(n)).isNotNull());
    c.ritirata()
        .forEach(
            n ->
                assertThat(data.getMap().getNeighbors(city))
                    .contains(data.getMap().getTerritoryOrThrow(n)));
  }

  @Test
  void theBoughtGuardsCountForTheShuttle() {
    final GamePlayer us = player("Americans");
    final Territory port = ForzaStabile.portoGuardie(data).iterator().next();
    data.performChange(ChangeFactory.addUnits(port, unit("destroyer", 1, "Italians")));
    data.performChange(ChangeFactory.addUnits(us, unit("destroyer", 3, "Americans")));
    on("forza_stabile_usa,porto_sicuro_usa");
    assertThat(ForzaStabile.guardieComprate(data, us)).isEmpty();
    on("forza_stabile_usa,porto_sicuro_usa,spola_navi_comprate");
    assertThat(ForzaStabile.guardieComprate(data, us))
        .hasSize(ForzaStabile.guardiaServe(data, us) - ForzaStabile.guardiaPorto(data, us).size());
  }

  @Test
  void onlyTheEmptyAmericanTransportsWait() {
    final GamePlayer us = player("Americans");
    final Territory sea = data.getMap().getTerritoryOrThrow("102 Sea Zone");
    final List<Unit> ships = unit("transport", 4, "Americans");
    data.performChange(ChangeFactory.addUnits(sea, ships));
    assertThat(SbarcoComune.soloVuoti(sea, us)).isTrue();
    assertThat(SbarcoComune.zoneVuoti(data, player("British"))).isEmpty();
    on("sbarco_comune,scorta_carichi");
    assertThat(SbarcoComune.zoneVuoti(data, player("British"))).containsKey(sea);
    assertThat(SbarcoComune.zoneVuoti(data, us)).isEmpty();
    final List<Unit> troops = unit("infantry", 1, "Americans");
    data.performChange(ChangeFactory.addUnits(sea, troops));
    troops.get(0).setTransportedBy(ships.get(0));
    assertThat(SbarcoComune.soloVuoti(sea, us)).isFalse();
  }

  private List<Unit> unit(final String type, final int n, final String owner) {
    return data.getUnitTypeList().getUnitTypeOrThrow(type).create(n, player(owner));
  }

  private void on(final String ids) {
    data.getProperties().set(StrategaInterruttori.KEY_ACCESI + "Allies", ids);
  }

  private GamePlayer player(final String n) {
    return data.getPlayerList().getPlayerId(n);
  }
}
