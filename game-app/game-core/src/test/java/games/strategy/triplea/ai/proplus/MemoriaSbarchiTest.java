package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import org.junit.jupiter.api.Test;

/** The memory of the landings goes through a saved game: a new AI goes on where it was. */
class MemoriaSbarchiTest extends AbstractClientSettingTestCase {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private final GamePlayer us = data.getPlayerList().getPlayerId("Americans");

  private static SbarcoConcentrato.Stato played() {
    final SbarcoConcentrato.Stato st = new SbarcoConcentrato.Stato();
    st.letta = true;
    st.round = 1;
    st.attese.put("t1", 1);
    st.rete.massimo = 42.5;
    st.rete.ultima = 40;
    st.rete.senzaCrescita = 2;
    st.rete.round = 1;
    st.ultimoRaduno = "91 Sea Zone";
    st.roundRaduno = 1;
    st.primoSbarco = true;
    return st;
  }

  @Test
  void aNewAiGoesOnFromTheSavedGame() throws Exception {
    MemoriaSbarchi.scrivi(data, us, played());
    final java.io.ByteArrayOutputStream saved = new java.io.ByteArrayOutputStream();
    try (java.io.ObjectOutputStream out = new java.io.ObjectOutputStream(saved)) {
      out.writeObject(data.getProperties().get(MemoriaSbarchi.KEY + "Americans"));
    }
    assertThat(saved.size()).isPositive();
    final SbarcoConcentrato.Stato st = new SbarcoConcentrato.Stato();
    MemoriaSbarchi.leggi(data, us, st);
    assertThat(st.attese).containsExactly(java.util.Map.entry("t1", 1));
    assertThat(st.rete.massimo).isEqualTo(42.5);
    assertThat(st.rete.ultima).isEqualTo(40);
    assertThat(st.rete.senzaCrescita).isEqualTo(2);
    assertThat(st.rete.round).isEqualTo(1);
    assertThat(st.ultimoRaduno).isEqualTo("91 Sea Zone");
    assertThat(st.roundRaduno).isEqualTo(1);
    assertThat(st.primoSbarco).isTrue();
  }

  @Test
  void anAiThatIsPlayingReadsNothing() {
    MemoriaSbarchi.scrivi(data, us, played());
    final SbarcoConcentrato.Stato st = new SbarcoConcentrato.Stato();
    st.round = 1;
    MemoriaSbarchi.leggi(data, us, st);
    assertThat(st.attese).isEmpty();
  }

  @Test
  void aBrokenOrAbsentMemoryChangesNothing() {
    final SbarcoConcentrato.Stato none = new SbarcoConcentrato.Stato();
    MemoriaSbarchi.leggi(data, us, none);
    assertThat(none.attese).isEmpty();
    data.getProperties().set(MemoriaSbarchi.KEY + "Americans", "{rotto");
    final SbarcoConcentrato.Stato broken = new SbarcoConcentrato.Stato();
    MemoriaSbarchi.leggi(data, us, broken);
    assertThat(broken.attese).isEmpty();
    assertThat(broken.ultimoRaduno).isEqualTo("-");
  }
}
