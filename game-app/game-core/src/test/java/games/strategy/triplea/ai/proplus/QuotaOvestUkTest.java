package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.triplea.ai.pro.ProPurchaseOrders;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The UK's western share: off by default, only for the UK, before the other orders. */
class QuotaOvestUkTest extends AbstractClientSettingTestCase {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private @TempDir Path profile;

  @BeforeEach
  void setUp() {
    System.setProperty(
        games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega.FOLDER_PROPERTY,
        profile.toString());
    for (final String n : List.of("Americans", "British")) {
      Stratega.registra(data, player(n));
    }
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(
        games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void offByDefaultInNoBoxAndOnlyForTheUk() {
    final StrategaInterruttori s = StrategaInterruttori.QUOTA_OVEST_UK;
    assertThat(s.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of("quota_ovest_uk")).contains(s);
    assertThat(Stratega.ALLEATI_CONSIGLIATI).doesNotContain(s);
    assertThat(Stratega.ALLEATI_FORTI).doesNotContain(s);
    assertThat(QuotaOvestUk.attiva(data, player("British"))).isFalse();
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "quota_ovest_uk");
    assertThat(QuotaOvestUk.attiva(data, player("British"))).isTrue();
    assertThat(QuotaOvestUk.attiva(data, player("Americans"))).isFalse();
    assertThat(RegistroDecisioni.TIPI).contains(QuotaOvestUk.TIPO);
    assertThat(RegistroDecisioni.MOTIVI).contains("QUOTA_OVEST_ACQUISTI");
  }

  @Test
  void theShareComesFirstAndTheOtherOrdersStay() {
    final GamePlayer uk = player("British");
    final ProPurchaseOrders.Mandatory bomber =
        new ProPurchaseOrders.Mandatory("bombardieri", List.of("bomber"), 1);
    final ProPurchaseOrders base =
        new ProPurchaseOrders("base", List.of(), List.of(bomber), List.of(), List.of(), 0);
    final ProPurchaseOrders o = QuotaOvestUk.ordini(data, uk, Optional.of(base));
    assertThat(o.minimumShare()).isEqualTo(50);
    assertThat(o.mandatory()).hasSizeGreaterThan(1).endsWith(bomber);
    final var costs = Impegno.costiAcquisto(data, uk);
    int spent = 0;
    for (final ProPurchaseOrders.Mandatory m : o.mandatory()) {
      if (m.equals(bomber)) {
        continue;
      }
      for (int i = 0; i < m.minimum(); i++) {
        spent += costs.get(m.unitTypes().get(i % m.unitTypes().size()));
      }
    }
    assertThat(spent).isPositive().isLessThanOrEqualTo(uk.getResources().getQuantity("PUs") / 2);
  }

  private GamePlayer player(final String name) {
    return data.getPlayerList().getPlayerId(name);
  }
}
