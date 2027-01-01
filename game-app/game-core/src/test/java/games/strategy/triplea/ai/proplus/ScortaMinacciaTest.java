package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.ai.pro.ProPurchaseOrders;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The US escort sized on the threat and the bombers bought again: off by default, and orders. */
class ScortaMinacciaTest extends AbstractClientSettingTestCase {
  private static final Map<String, Integer> MINIMUM =
      Map.of(
          "carrier",
          2,
          "fighter",
          2,
          "tactical_bomber",
          2,
          "cruiser",
          1,
          "bomber",
          3,
          "destroyer",
          0);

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
  void offByDefaultTheEscortInTheAlliesBoxAndOnlyWithTheForce() {
    assertThat(Stratega.ALLEATI_CONSIGLIATI)
        .contains(StrategaInterruttori.SCORTA_MINACCIA_USA)
        .doesNotContain(StrategaInterruttori.BOMBARDIERI_SEMPRE);
    for (final StrategaInterruttori s :
        List.of(
            StrategaInterruttori.SCORTA_MINACCIA_USA, StrategaInterruttori.BOMBARDIERI_SEMPRE)) {
      assertThat(s.predefinito()).isFalse();
      assertThat(StrategaInterruttori.of(s.id())).contains(s);
      assertThat(Stratega.ASSE_CONSIGLIATO).doesNotContain(s);
    }
    on("scorta_minaccia_usa");
    assertThat(ScortaMinaccia.attiva(data, player("Americans"))).isFalse();
    on("forza_stabile_usa,scorta_minaccia_usa");
    assertThat(ScortaMinaccia.attiva(data, player("Americans"))).isTrue();
    assertThat(ScortaMinaccia.attiva(data, player("British"))).isFalse();
  }

  @Test
  void fromRoundFourOnlyTheMinimumWithoutAThreat() {
    completeTheMinimum();
    round(4);
    on("forza_stabile_usa");
    assertThat(force(ForzaStabile.ordini(data, player("Americans")))).isPositive();
    on("forza_stabile_usa,scorta_minaccia_usa");
    assertThat(force(ForzaStabile.ordini(data, player("Americans")))).isZero();
    assertThat(ScortaMinaccia.extra(data, player("Americans"))).isEmpty();
  }

  @Test
  void theMinimumIsANumberOfPlanesAndPusOfShipsDrawnAtRandom() {
    final ScortaMinaccia.Config c = ScortaMinaccia.Config.get();
    final Map<String, Integer> costs =
        Map.of(
            "carrier",
            16,
            "destroyer",
            8,
            "fighter",
            10,
            "cruiser",
            12,
            "tactical_bomber",
            11,
            "bomber",
            12);
    final java.util.Set<List<String>> seen = new java.util.HashSet<>();
    for (int seed = 0; seed < 50; seed++) {
      final List<String> buy =
          ScortaMinaccia.mancanti(Map.of(), costs, 2, c, new java.util.Random(seed));
      seen.add(buy.stream().sorted().toList());
      assertThat(buy.stream().filter("fighter"::equals)).hasSize(2);
      assertThat(buy.stream().filter("tactical_bomber"::equals)).hasSize(2);
      assertThat(buy.stream().filter("carrier"::equals)).hasSizeGreaterThanOrEqualTo(2);
      assertThat(
              buy.stream()
                  .filter(t -> !"fighter".equals(t) && !"tactical_bomber".equals(t))
                  .mapToInt(costs::get)
                  .sum())
          .isBetween(44, 59);
    }
    assertThat(seen.size()).isGreaterThan(1);
    // before the landing: one carrier and the second fighter are enough
    assertThat(
            ScortaMinaccia.mancanti(
                Map.of("fighter", 1, "cruiser", 1, "bomber", 1),
                costs,
                2,
                c.nel(1),
                new java.util.Random(1)))
        .containsExactly("carrier", "fighter");
    assertThat(ScortaMinaccia.terra(Map.of(), costs, c.nel(5), 60)).isEmpty();
    assertThat(c.nel(6)).isEqualTo(c);
    // complete: nothing
    assertThat(
            ScortaMinaccia.mancanti(
                Map.of("carrier", 2, "fighter", 2, "tactical_bomber", 2, "cruiser", 1),
                costs,
                2,
                c,
                new java.util.Random(1)))
        .isEmpty();
    // the bombers: one a turn up to three
    assertThat(ScortaMinaccia.terra(Map.of("bomber", 1), costs, c, 60)).containsExactly("bomber");
    assertThat(ScortaMinaccia.terra(Map.of("bomber", 3), costs, c, 60)).isEmpty();
    assertThat(ScortaMinaccia.terra(Map.of(), costs, c, 11)).isEmpty();
    assertThat(ScortaMinaccia.entro(List.of("carrier", "fighter", "destroyer"), costs, 20))
        .containsExactly("carrier");
    assertThat(ScortaMinaccia.entro(List.of("carrier", "fighter", "destroyer"), costs, 24))
        .containsExactly("carrier", "destroyer");
  }

  @Test
  void thePiecesAnswerShipsAndPlanes() {
    final List<ScortaMinaccia.Pezzo> pieces = ScortaMinaccia.Config.get().pezzi();
    assertThat(pieces).anyMatch(p -> p.tipi().equals(List.of("destroyer")));
    assertThat(pieces).anyMatch(p -> p.tipi().contains("carrier") && p.tipi().contains("fighter"));
    assertThat(pieces).allMatch(p -> p.massimo() > 0);
  }

  @Test
  void aPlaneEscortsOnlyWithACarrier() {
    final List<Unit> force = new java.util.ArrayList<>(temp("fighter", 3));
    force.addAll(temp("destroyer", 1));
    assertThat(ScortaMinaccia.gruppi(force)).hasSize(1).allMatch(g -> g.size() == 1);
    force.addAll(temp("carrier", 1));
    assertThat(ScortaMinaccia.gruppi(force).stream().map(List::size)).containsExactly(1, 3);
  }

  @Test
  void theRaidIsTheBestPlanesThenShipsWithoutTroopsAndTransports() {
    final List<Unit> attack = new java.util.ArrayList<>(temp("armour", 3));
    attack.addAll(temp("transport", 1));
    attack.addAll(temp("battleship", 1));
    attack.addAll(temp("fighter", 1));
    final java.util.function.ToIntFunction<Unit> value =
        u -> "battleship".equals(u.getType().getName()) ? 20 : 10;
    assertThat(ScortaMinaccia.incursione(attack, value, 2).stream().map(u -> u.getType().getName()))
        .containsExactly("fighter", "battleship");
    assertThat(ScortaMinaccia.incursione(temp("armour", 3), value, 2)).isEmpty();
    assertThat(ScortaMinaccia.Config.get().incursione()).isPositive();
  }

  @Test
  void theShipsThatFoughtStillCoverTheirZone() {
    final GamePlayer us = player("Americans");
    final Territory sea = data.getMap().getTerritoryOrThrow("101 Sea Zone");
    final List<Unit> fleet =
        new java.util.ArrayList<>(
            data.getUnitTypeList().getUnitTypeOrThrow("carrier").create(1, us));
    fleet.addAll(data.getUnitTypeList().getUnitTypeOrThrow("fighter").create(2, us));
    data.performChange(ChangeFactory.addUnits(sea, fleet));
    data.performChange(ChangeFactory.markNoMovementChange(fleet));
    assertThat(fleet.get(0).getMovementLeft().intValue()).isNegative();
    on("forza_stabile_usa");
    assertThat(escorts(us, sea)).doesNotContainAnyElementsOf(fleet);
    on("forza_stabile_usa,scorta_minaccia_usa");
    assertThat(escorts(us, sea)).containsAll(fleet);
    // it cannot leave
    final Territory next = data.getMap().getNeighbors(sea, Territory::isWater).iterator().next();
    assertThat(escorts(us, next)).doesNotContainAnyElementsOf(fleet);
  }

  private List<Unit> escorts(final GamePlayer us, final Territory z) {
    return ScortaSbarco.candidati(data, us, z, java.util.Set.of(), java.util.Set.of()).stream()
        .flatMap(List::stream)
        .toList();
  }

  private List<Unit> temp(final String type, final int n) {
    return data.getUnitTypeList().getUnitTypeOrThrow(type).createTemp(n, player("Americans"));
  }

  @Test
  void theEscortOfAPointNeverCostsMoreThanWhatItProtects() {
    assertThat(ScortaMinaccia.conviene(20, 20, 40, 1)).isTrue();
    assertThat(ScortaMinaccia.conviene(20, 28, 40, 1)).isFalse();
    assertThat(ScortaMinaccia.conviene(0, 8, 7, 1)).isFalse();
    assertThat(ScortaMinaccia.Config.get().fattoreValore()).isEqualTo(1.0);
    for (final StrategaInterruttori s :
        List.of(StrategaInterruttori.SCORTA_PROPORZIONATA, StrategaInterruttori.NAVI_PER_TRUPPE)) {
      assertThat(s.predefinito()).isFalse();
      assertThat(StrategaInterruttori.of(s.id())).contains(s);
    }
    on("forza_stabile_usa,scorta_minaccia_usa");
    assertThat(ScortaMinaccia.proporzionata(data, player("Americans"))).isFalse();
    on("forza_stabile_usa,scorta_minaccia_usa,scorta_proporzionata");
    assertThat(ScortaMinaccia.proporzionata(data, player("Americans"))).isTrue();
    assertThat(ScortaMinaccia.proporzionata(data, player("British"))).isFalse();
  }

  @Test
  void theBombersComeBackFromTheirRound() {
    final ProPurchaseOrders.Mandatory two =
        new ProPurchaseOrders.Mandatory("bomber", List.of("bomber"), 2, "Eastern United States");
    final Optional<ProPurchaseOrders> base =
        Optional.of(
            new ProPurchaseOrders("prova", List.of(), List.of(two), List.of(), List.of(), 0));
    final Map<String, Integer> costs = Map.of("bomber", 12);
    round(6);
    on("bombardamento_germania");
    assertThat(BombardieriSempre.ordine(data, player("Americans"), base, costs, 60)).isEmpty();
    on("bombardamento_germania,bombardieri_sempre");
    final var order = BombardieriSempre.ordine(data, player("Americans"), base, costs, 60);
    assertThat(order).isPresent();
    assertThat(order.get().minimum()).isEqualTo(1);
    assertThat(BombardieriSempre.spesa(order, costs)).isEqualTo(12);
    assertThat(BombardieriSempre.ordine(data, player("Americans"), base, costs, 11)).isEmpty();
    round(5);
    assertThat(BombardieriSempre.ordine(data, player("Americans"), base, costs, 60)).isEmpty();
  }

  private long force(final ProPurchaseOrders o) {
    return o.mandatory().stream().filter(m -> m.category().startsWith("forza_")).count();
  }

  private void completeTheMinimum() {
    final Territory sea =
        data.getMap().getTerritories().stream()
            .filter(Territory::isWater)
            .findFirst()
            .orElseThrow();
    MINIMUM.forEach(
        (t, n) -> {
          final List<Unit> units =
              data.getUnitTypeList().getUnitTypeOrThrow(t).create(n, player("Americans"));
          data.performChange(ChangeFactory.addUnits(sea, units));
        });
    // not more than the minimum
    MINIMUM.forEach(
        (t, n) -> {
          int extra = ScortaMinaccia.posseduti(data, player("Americans")).get(t) - n;
          for (final Territory x : data.getMap().getTerritories()) {
            for (final Unit u : List.copyOf(x.getUnitCollection().getUnits())) {
              if (extra > 0
                  && u.isOwnedBy(player("Americans"))
                  && u.getType().getName().equals(t)) {
                data.performChange(ChangeFactory.removeUnits(x, List.of(u)));
                extra--;
              }
            }
          }
        });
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
