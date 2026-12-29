package org.triplea.proplus.autoplay;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.history.Event;
import games.strategy.engine.history.HistoryNode;
import games.strategy.triplea.Constants;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;
import javax.swing.tree.TreeNode;
import lombok.extern.slf4j.Slf4j;

/**
 * Every step of a game, for all the nations and all the units (28/12): {@code mosse.jsonl.gz}, one
 * line per step with the events of the game history (purchases, moves, battles with their
 * casualties, raids) and what changed on the board since the line before (new units, units moved,
 * loaded, unloaded or captured, units gone, owners of the territories, PUs). Read only: it changes
 * nothing in the game.
 */
@Slf4j
final class RegistroMosse implements AutoCloseable {
  static final String FILE = "mosse.jsonl.gz";

  private final GameData data;
  private final Writer out;
  private final Map<UUID, Integer> ids = new HashMap<>();
  private final Map<Integer, String> known = new HashMap<>();
  private final Map<String, String> owners = new HashMap<>();
  private int nextId = 1;
  private int seenRounds;
  private int seenSteps;
  private int seenEvents;

  RegistroMosse(final GameData data, final Path folder) throws IOException {
    this.data = data;
    out =
        new OutputStreamWriter(
            new GZIPOutputStream(Files.newOutputStream(folder.resolve(FILE)), 8192, true),
            StandardCharsets.UTF_8);
    step(0, "inizio", "-");
  }

  /** The line of a step that just ended. */
  void step(final int round, final String step, final String nation) {
    try {
      final JsonObject line = new JsonObject();
      line.addProperty("r", round);
      line.addProperty("s", step);
      line.addProperty("p", nation);
      final JsonArray events = events();
      if (!events.isEmpty()) {
        line.add("ev", events);
      }
      board(line);
      out.write(line + "\n");
      out.flush();
    } catch (final IOException | RuntimeException e) {
      log.error("Registro delle mosse", e);
    }
  }

  private void board(final JsonObject line) {
    final JsonArray added = new JsonArray();
    final JsonArray changed = new JsonArray();
    final JsonArray gone = new JsonArray();
    final JsonArray owned = new JsonArray();
    final Set<Integer> present = new HashSet<>();
    for (final Territory t : data.getMap().getTerritories()) {
      final String owner = t.getOwner().getName();
      if (!owner.equals(owners.put(t.getName(), owner))) {
        owned.add(array(t.getName(), owner));
      }
      for (final Unit u : t.getUnits()) {
        final int id = id(u);
        present.add(id);
        final int transport = u.getTransportedBy() == null ? 0 : id(u.getTransportedBy());
        final String now =
            t.getName()
                + "|"
                + u.getOwner().getName()
                + "|"
                + transport
                + "|"
                + u.getHits()
                + "|"
                + u.getUnitDamage();
        final String before = known.put(id, now);
        if (now.equals(before)) {
          continue;
        }
        final JsonArray unit = new JsonArray();
        unit.add(id);
        if (before == null) {
          unit.add(u.getType().getName());
        }
        unit.add(t.getName());
        unit.add(u.getOwner().getName());
        unit.add(transport);
        unit.add(u.getHits());
        unit.add(u.getUnitDamage());
        (before == null ? added : changed).add(unit);
      }
    }
    known
        .keySet()
        .removeIf(
            id -> {
              if (present.contains(id)) {
                return false;
              }
              gone.add(id);
              return true;
            });
    put(line, "n", added);
    put(line, "m", changed);
    put(line, "x", gone);
    put(line, "o", owned);
    final JsonObject pus = new JsonObject();
    for (final GamePlayer p : data.getPlayerList().getPlayers()) {
      final int pu = p.getResources().getQuantity(Constants.PUS);
      if (pu != 0) {
        pus.addProperty(p.getName(), pu);
      }
    }
    line.add("pu", pus);
  }

  private static void put(final JsonObject line, final String key, final JsonArray values) {
    if (!values.isEmpty()) {
      line.add(key, values);
    }
  }

  private static JsonArray array(final String... values) {
    final JsonArray a = new JsonArray();
    for (final String v : values) {
      a.add(v);
    }
    return a;
  }

  private int id(final Unit u) {
    return ids.computeIfAbsent(u.getId(), k -> nextId++);
  }

  /** The events of the history not written yet, each with the texts of its children. */
  private JsonArray events() {
    final JsonArray events = new JsonArray();
    final TreeNode root = (TreeNode) data.getHistory().getRoot();
    while (seenRounds < root.getChildCount()) {
      final TreeNode round = root.getChildAt(seenRounds);
      while (seenSteps < round.getChildCount()) {
        final TreeNode step = round.getChildAt(seenSteps);
        while (seenEvents < step.getChildCount()) {
          final TreeNode node = step.getChildAt(seenEvents);
          if (node instanceof Event event) {
            final JsonArray e = new JsonArray();
            e.add(event.getTitle());
            children(node, e);
            events.add(e);
          }
          seenEvents++;
        }
        if (seenSteps == round.getChildCount() - 1) {
          break;
        }
        seenSteps++;
        seenEvents = 0;
      }
      if (seenRounds == root.getChildCount() - 1) {
        break;
      }
      seenRounds++;
      seenSteps = 0;
      seenEvents = 0;
    }
    return events;
  }

  private static void children(final TreeNode node, final JsonArray to) {
    for (int i = 0; i < node.getChildCount(); i++) {
      if (node.getChildAt(i) instanceof HistoryNode child) {
        to.add(child.getTitle());
        children(child, to);
      }
    }
  }

  @Override
  public void close() {
    try {
      out.close();
    } catch (final IOException e) {
      log.error("Registro delle mosse", e);
    }
  }
}
