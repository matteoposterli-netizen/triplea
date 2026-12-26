package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.triplea.ai.pro.ProPurchaseOrders;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import javax.annotation.Nullable;

/**
 * BOMBARDIERI PRESTO (26/12, Matteo), switch {@code bombardieri_presto}, off, in no box, data
 * {@value #RESOURCE}; only with {@link BombardamentoGermania} on. Each nation of the data owns a
 * number of bombers that grows with the round and buys the missing ones before anything else; they
 * stay out of Hard's attacks from the first round, wait at the factory until the war, then fly to
 * the base near the targets and raid from the data's round. The transports bought in the first
 * rounds are capped: the rest goes in troops.
 */
final class BombardieriPresto {
  private BombardieriPresto() {}

  static final String RESOURCE = "proplus/strategia/bombardieri-presto.json";

  record Config(
      Map<String, TreeMap<Integer, Integer>> posseduti,
      int massimoTurno,
      int basiDalRound,
      int incursioniDalRound,
      Map<String, TreeMap<Integer, Integer>> trasportiMassimi) {
    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in =
            BombardieriPresto.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          final JsonObject p =
              JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                  .getAsJsonObject()
                  .getAsJsonObject("parametri");
          cache =
              new Config(
                  perRound(p, "posseduti"),
                  p.getAsJsonObject("massimo_turno").get("valore").getAsInt(),
                  p.getAsJsonObject("basi_dal_round").get("valore").getAsInt(),
                  p.getAsJsonObject("incursioni_dal_round").get("valore").getAsInt(),
                  perRound(p, "trasporti_massimi"));
        } catch (final IOException e) {
          throw new IllegalStateException("File dei bombardieri non valido: " + e, e);
        }
      }
      return cache;
    }

    private static Map<String, TreeMap<Integer, Integer>> perRound(
        final JsonObject p, final String key) {
      final Map<String, TreeMap<Integer, Integer>> out = new HashMap<>();
      for (final var n : p.getAsJsonObject(key).getAsJsonObject("valore").entrySet()) {
        final TreeMap<Integer, Integer> rounds = new TreeMap<>();
        n.getValue()
            .getAsJsonObject()
            .entrySet()
            .forEach(e -> rounds.put(Integer.valueOf(e.getKey()), e.getValue().getAsInt()));
        out.put(n.getKey(), rounds);
      }
      return out;
    }
  }

  static boolean attiva(@Nullable final GameState data, @Nullable final GamePlayer player) {
    return data != null
        && player != null
        && Config.get().posseduti().containsKey(player.getName())
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.BOMBARDIERI_PRESTO)
        && BombardamentoGermania.attivo(data, player);
  }

  /** The bombers to own in {@code round}: the last step of the data reached (pure). */
  static int obiettivo(final TreeMap<Integer, Integer> steps, final int round) {
    final var e = steps.floorEntry(round);
    return e == null ? 0 : e.getValue();
  }

  /** The bombers missing this turn, without looking at the money. */
  static int mancanti(final GameState data, final GamePlayer player) {
    final Config c = Config.get();
    final int own =
        BombardamentoGermania.proprie(data, player, LeveAlleatiForti.Config.get().bombTipo())
            .size();
    final int wanted =
        obiettivo(c.posseduti().get(player.getName()), data.getSequence().getRound());
    return Math.max(0, Math.min(c.massimoTurno(), wanted - own));
  }

  /** The bombers to buy first within {@code pus}; empty with the switch off. */
  static Optional<ProPurchaseOrders.Mandatory> ordine(
      final GameState data,
      final GamePlayer player,
      final Map<String, Integer> costs,
      final int pus) {
    if (!attiva(data, player)) {
      return Optional.empty();
    }
    final LeveAlleatiForti.Config c = LeveAlleatiForti.Config.get();
    final int cost = costs.getOrDefault(c.bombTipo(), 0);
    final int n = cost <= 0 ? 0 : Math.min(mancanti(data, player), Math.max(0, pus) / cost);
    return n <= 0
        ? Optional.empty()
        : Optional.of(
            new ProPurchaseOrders.Mandatory(
                c.bombTipo(),
                List.of(c.bombTipo()),
                n,
                c.bombNazioni().get(player.getName()).fabbrica()));
  }

  /** The transports that can be bought this turn; no limit with the switch off or without data. */
  static int trasportiMassimi(final GameState data, final GamePlayer player) {
    if (!attiva(data, player)) {
      return Integer.MAX_VALUE;
    }
    // the last step of the data reached holds for the rounds after it
    final var step =
        Config.get()
            .trasportiMassimi()
            .getOrDefault(player.getName(), new TreeMap<>())
            .floorEntry(data.getSequence().getRound());
    return step == null ? Integer.MAX_VALUE : step.getValue();
  }

  /** The round of the first raids. */
  static int incursioniDalRound(final GameState data, final GamePlayer player) {
    return attiva(data, player)
        ? Config.get().incursioniDalRound()
        : LeveAlleatiForti.Config.get().incursioniDalRound();
  }

  /** The round from which the bombers fly to the base near the targets. */
  static int basiDalRound(final GameState data, final GamePlayer player) {
    return attiva(data, player)
        ? Config.get().basiDalRound()
        : LeveAlleatiForti.Config.get().basiDalRound();
  }
}
