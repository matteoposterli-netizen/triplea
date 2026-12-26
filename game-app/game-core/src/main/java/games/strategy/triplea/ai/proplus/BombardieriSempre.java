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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.annotation.Nullable;

/**
 * BOMBARDIERI SEMPRE (26/12, Matteo), switch {@code bombardieri_sempre}, off, in no box, data
 * {@value #RESOURCE}. {@link ForzaStabile} replaces every US order and {@link QuotaOvestUk} leaves
 * little to the others, so the bombers {@link BombardamentoGermania} orders were not bought any
 * more. With the switch on they come first, a few a turn, from the round after the first landings.
 */
final class BombardieriSempre {
  private BombardieriSempre() {}

  static final String RESOURCE = "proplus/strategia/bombardieri-sempre.json";

  record Config(int dalRound, int massimoTurno) {
    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in =
            BombardieriSempre.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          final JsonObject p =
              JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                  .getAsJsonObject()
                  .getAsJsonObject("parametri");
          cache =
              new Config(
                  p.getAsJsonObject("dal_round").get("valore").getAsInt(),
                  p.getAsJsonObject("massimo_turno").get("valore").getAsInt());
        } catch (final IOException e) {
          throw new IllegalStateException("File dei bombardieri non valido: " + e, e);
        }
      }
      return cache;
    }
  }

  /**
   * The bombers among the orders of {@code base} to buy before the rest, within {@code pus}; empty
   * with the switch off, before the round of the data or without such an order.
   */
  static Optional<ProPurchaseOrders.Mandatory> ordine(
      final GameState data,
      final GamePlayer player,
      final Optional<ProPurchaseOrders> base,
      final Map<String, Integer> costs,
      final int pus) {
    if (BombardieriPresto.attiva(data, player)) {
      return BombardieriPresto.ordine(data, player, costs, pus);
    }
    if (base.isEmpty()
        || !TrasportiUsa.acceso(data, player, StrategaInterruttori.BOMBARDIERI_SEMPRE)
        || !BombardamentoGermania.attivo(data, player)
        // the minimum of the escort lever has its own bombers
        || ScortaMinaccia.attiva(data, player)
        || data.getSequence().getRound() < Config.get().dalRound()) {
      return Optional.empty();
    }
    final String type = LeveAlleatiForti.Config.get().bombTipo();
    final int cost = costs.getOrDefault(type, 0);
    return base.get().mandatory().stream()
        .filter(m -> m.unitTypes().equals(List.of(type)))
        .findFirst()
        .map(
            m ->
                new ProPurchaseOrders.Mandatory(
                    m.category(),
                    m.unitTypes(),
                    cost <= 0
                        ? 0
                        : Math.min(Math.min(m.minimum(), Config.get().massimoTurno()), pus / cost),
                    m.factory()))
        .filter(m -> m.minimum() > 0);
  }

  /** What the order costs. */
  static int spesa(
      final Optional<ProPurchaseOrders.Mandatory> order, final Map<String, Integer> costs) {
    return order.map(m -> m.minimum() * costs.getOrDefault(m.unitTypes().get(0), 0)).orElse(0);
  }
}
