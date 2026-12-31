package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import java.io.Serializable;

/**
 * The memory of the landings across a saved game (31/12): {@link SbarcoConcentrato.Stato} lived
 * only in the AI, so a game closed and opened again forgot how long each transport had waited, the
 * growth of the network, the last gathering zone and the first landing. It is written in the game
 * after the combat and the non-combat move, and read once by a new AI. In a game that is never
 * closed nothing changes. What lasts one move only (reservations, garrisons) is not kept.
 */
final class MemoriaSbarchi {
  private MemoriaSbarchi() {}

  static final String KEY = "Pro+ memoria sbarchi: ";

  /** Reads the memory into the state of a new AI; nothing the next times. Never throws. */
  static void leggi(
      final GameData data, final GamePlayer player, final SbarcoConcentrato.Stato st) {
    if (st.letta) {
      return;
    }
    st.letta = true;
    if (st.round >= 0
        || !(data.getProperties().get(KEY + player.getName()) instanceof String json)
        || json.isBlank()) {
      return;
    }
    try {
      final JsonObject o = JsonParser.parseString(json).getAsJsonObject();
      if (o.get("round").getAsInt() > data.getSequence().getRound()) {
        return;
      }
      final java.util.Map<String, Integer> waits = new java.util.TreeMap<>();
      o.getAsJsonObject("attese")
          .entrySet()
          .forEach(e -> waits.put(e.getKey(), e.getValue().getAsInt()));
      final double max = o.get("rete_massimo").getAsDouble();
      final double last = o.get("rete_ultima").getAsDouble();
      final int still = o.get("rete_senza_crescita").getAsInt();
      final int netRound = o.get("rete_round").getAsInt();
      final String gathering = o.get("ultimo_raduno").getAsString();
      final int gatheringRound = o.get("round_raduno").getAsInt();
      final boolean landed = o.get("primo_sbarco").getAsBoolean();
      st.attese.putAll(waits);
      st.rete.massimo = max;
      st.rete.ultima = last;
      st.rete.senzaCrescita = still;
      st.rete.round = netRound;
      st.ultimoRaduno = gathering;
      st.roundRaduno = gatheringRound;
      st.primoSbarco = landed;
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] MEMORIA SBARCHI: non leggibile, si riparte: " + e);
    }
  }

  /** Writes the memory in the game. */
  static void scrivi(
      final GameData data, final GamePlayer player, final SbarcoConcentrato.Stato st) {
    final JsonObject o = new JsonObject();
    o.addProperty("round", data.getSequence().getRound());
    final JsonObject waits = new JsonObject();
    st.attese.forEach(waits::addProperty);
    o.add("attese", waits);
    o.addProperty("rete_massimo", st.rete.massimo);
    o.addProperty("rete_ultima", st.rete.ultima);
    o.addProperty("rete_senza_crescita", st.rete.senzaCrescita);
    o.addProperty("rete_round", st.rete.round);
    o.addProperty("ultimo_raduno", st.ultimoRaduno);
    o.addProperty("round_raduno", st.roundRaduno);
    o.addProperty("primo_sbarco", st.primoSbarco);
    data.getProperties().set(KEY + player.getName(), (Serializable) null);
    data.getProperties().set(KEY + player.getName(), o.toString());
  }
}
