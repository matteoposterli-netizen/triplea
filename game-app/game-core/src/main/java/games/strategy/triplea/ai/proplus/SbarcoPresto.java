package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Territory;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;
import javax.annotation.Nullable;

/**
 * SBARCO PRESTO (25/12, Matteo), switch {@code sbarco_presto}, off, in no box, data {@value
 * #RESOURCE}: the two losses of time before the first landing, seen in 90 games (at least 10 allied
 * units in western Europe at the end of round 5 in 49; Moscow falls less in those).
 *
 * <ol>
 *   <li><b>Stage</b>: the force on board chose a gathering zone two turns away; its stops, read
 *       without the escort, were all unsafe and the whole fleet stayed at home for a round (19 of
 *       the 41 late games). It now gathers first in a zone it reaches this turn, if it holds there
 *       with the escort, and one from which the cargo beats a target next turn.
 *   <li><b>No detour</b>: after the wait the force does not land far from every important target;
 *       it stays on board, up to the longest wait of the network.
 * </ol>
 */
public final class SbarcoPresto {
  private SbarcoPresto() {}

  public static final String RESOURCE = "proplus/strategia/sbarco-presto.json";

  record Config(List<String> nazioni, double quotaInPortata, int zoneValutate) {

    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = SbarcoPresto.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          cache =
              parse(
                  JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                      .getAsJsonObject());
        } catch (final IOException e) {
          throw new IllegalStateException("File di sbarco_presto non valido: " + e, e);
        }
      }
      return cache;
    }

    static Config parse(final JsonObject o) {
      final List<String> nations = new ArrayList<>();
      v(o, "nazioni").getAsJsonArray().forEach(e -> nations.add(e.getAsString()));
      final JsonObject p = o.getAsJsonObject("parametri");
      return new Config(
          List.copyOf(nations),
          v(p, "quota_in_portata").getAsDouble(),
          v(p, "zone_valutate").getAsInt());
    }

    private static JsonElement v(final JsonObject o, final String key) {
      return o.getAsJsonObject(key).get("valore");
    }
  }

  static boolean attiva(@Nullable final GameState data, @Nullable final GamePlayer player) {
    return data != null
        && player != null
        && Config.get().nazioni().contains(player.getName())
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.SBARCO_PRESTO);
  }

  /**
   * The gathering zones by the best target the cargo beats today (pure): only those with one, if
   * any has it (a zone that sees only a fortress leads nowhere next turn); ties: the order given.
   */
  static List<Territory> ordine(final List<Territory> zones, final Map<Territory, Double> beaten) {
    if (zones.stream().noneMatch(beaten::containsKey)) {
      return zones;
    }
    return zones.stream()
        .filter(beaten::containsKey)
        .sorted(Comparator.comparingDouble((Territory z) -> -beaten.get(z)))
        .toList();
  }

  /**
   * The gathering zones, in the order given, that enough of the {@code total} transports reach this
   * turn (pure).
   */
  static List<Territory> vicine(
      final List<Territory> zones,
      final ToIntFunction<Territory> reachNow,
      final int total,
      final Config c) {
    return zones.stream()
        .filter(
            z -> reachNow.applyAsInt(z) > 0 && reachNow.applyAsInt(z) >= c.quotaInPortata() * total)
        .limit(c.zoneValutate())
        .toList();
  }
}
