package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.ai.pro.ProPurchaseOrders;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The bombers bought early: off by default, how many a round, the cap on the transports. */
class BombardieriPrestoTest extends AbstractClientSettingTestCase {
  private static final Map<String, Integer> COSTS = Map.of("bomber", 12);
  private static final String ON = "bombardamento_germania,bombardieri_presto";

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
  void offByDefaultInNoBoxAndOnlyWithTheRaids() {
    final StrategaInterruttori s = StrategaInterruttori.BOMBARDIERI_PRESTO;
    assertThat(s.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of(s.id())).contains(s);
    assertThat(Stratega.ALLEATI_CONSIGLIATI).doesNotContain(s);
    assertThat(Stratega.ASSE_CONSIGLIATO).doesNotContain(s);
    on("bombardamento_germania");
    round(4);
    assertThat(BombardieriPresto.attiva(data, player("Americans"))).isFalse();
    assertThat(BombardieriPresto.trasportiMassimi(data, player("Americans")))
        .isEqualTo(Integer.MAX_VALUE);
    assertThat(BombardieriPresto.incursioniDalRound(data, player("Americans"))).isEqualTo(5);
    on(ON);
    assertThat(BombardieriPresto.attiva(data, player("Americans"))).isTrue();
    assertThat(BombardieriPresto.attiva(data, player("Germans"))).isFalse();
    assertThat(BombardieriPresto.incursioniDalRound(data, player("Americans"))).isEqualTo(4);
    assertThat(BombardieriPresto.trasportiMassimi(data, player("Americans"))).isEqualTo(2);
    round(8);
    assertThat(BombardieriPresto.trasportiMassimi(data, player("Americans"))).isEqualTo(2);
    round(1);
    assertThat(BombardieriPresto.trasportiMassimi(data, player("Americans")))
        .isEqualTo(Integer.MAX_VALUE);
    assertThat(BombardieriPresto.trasportiMassimi(data, player("British")))
        .isEqualTo(Integer.MAX_VALUE);
  }

  @Test
  void theNumberGrowsWithTheRound() {
    final TreeMap<Integer, Integer> steps = new TreeMap<>(Map.of(2, 2, 3, 3, 4, 4));
    assertThat(BombardieriPresto.obiettivo(steps, 1)).isZero();
    assertThat(BombardieriPresto.obiettivo(steps, 3)).isEqualTo(3);
    assertThat(BombardieriPresto.obiettivo(steps, 9)).isEqualTo(4);
  }

  @Test
  void oneATurnUntilTheNumberIsOwned() {
    final GamePlayer us = player("Americans");
    on(ON);
    own(us, 1);
    round(1);
    assertThat(BombardieriPresto.ordine(data, us, COSTS, 35)).isEmpty();
    round(2);
    final var order = BombardieriPresto.ordine(data, us, COSTS, 35);
    assertThat(order).isPresent();
    assertThat(order.get().minimum()).isEqualTo(1);
    assertThat(order.get().factory()).isEqualTo("Eastern United States");
    assertThat(BombardieriPresto.ordine(data, us, COSTS, 11)).isEmpty();
    round(6);
    assertThat(BombardieriPresto.ordine(data, us, COSTS, 60).get().minimum()).isEqualTo(1);
    own(us, 4);
    assertThat(BombardieriPresto.ordine(data, us, COSTS, 60)).isEmpty();
  }

  @Test
  void theForceBuysTheBomberFirstAndNoMoreShipsThanTheCap() {
    final GamePlayer us = player("Americans");
    own(us, 1);
    data.performChange(
        ChangeFactory.changeResourcesChange(
            us, data.getResourceList().getResourceOrThrow("PUs"), 100));
    round(4);
    on(ON + ",forza_stabile_usa,scorta_minaccia_usa");
    final ProPurchaseOrders o = ForzaStabile.ordini(data, us);
    assertThat(count(o, "bomber")).isEqualTo(1);
    assertThat(o.mandatory().get(0).unitTypes()).containsExactly("bomber");
    assertThat(count(o, "transport")).isLessThanOrEqualTo(2);
  }

  private static int count(final ProPurchaseOrders o, final String type) {
    return o.mandatory().stream()
        .filter(m -> m.unitTypes().equals(List.of(type)))
        .mapToInt(ProPurchaseOrders.Mandatory::minimum)
        .sum();
  }

  /** Exactly {@code n} bombers on the map. */
  private void own(final GamePlayer player, final int n) {
    for (final Territory t : data.getMap().getTerritories()) {
      final var here =
          t.getUnitCollection().stream()
              .filter(u -> u.isOwnedBy(player) && u.getType().getName().equals("bomber"))
              .toList();
      if (!here.isEmpty()) {
        data.performChange(ChangeFactory.removeUnits(t, here));
      }
    }
    data.performChange(
        ChangeFactory.addUnits(
            data.getMap().getTerritoryOrThrow("Eastern United States"),
            data.getUnitTypeList().getUnitTypeOrThrow("bomber").create(n, player)));
  }

  private void on(final String switches) {
    StrategaInterruttori.accendi(data.getProperties(), "Allies", switches);
  }

  private void round(final int round) {
    data.getSequence().setRoundAndStep(round, "Combat Move", player("Americans"));
  }

  private GamePlayer player(final String n) {
    return data.getPlayerList().getPlayerId(n);
  }
}
