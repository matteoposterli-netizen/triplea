package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonParser;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.Matches;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import javax.annotation.Nullable;

/**
 * 23/12, two separate levers on the US transports, both off and in no box:
 *
 * <ul>
 *   <li>{@code tetto_trasporti_usa}: Hard's sea step buys no US transport above {@code massimo}
 *       (owned and being bought); at the cap it buys troops for the coast, up to a full load of the
 *       fleet (Hard buys them only paired with a new transport);
 *   <li>{@code precedenza_usa_ponte}: the British bridge ({@link PonteAlleato}) leaves the empty US
 *       transports that the US troops on the coasts of the same sea zone fill.
 * </ul>
 */
public final class TrasportiUsa {
  private TrasportiUsa() {}

  public static final String RESOURCE = "proplus/strategia/trasporti-usa.json";
  private static final String USA = "Americans";

  private static @Nullable Integer massimo;

  static synchronized int massimo() {
    if (massimo == null) {
      try (InputStream in = TrasportiUsa.class.getClassLoader().getResourceAsStream(RESOURCE)) {
        if (in == null) {
          throw new IllegalStateException("manca " + RESOURCE);
        }
        massimo =
            JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                .getAsJsonObject()
                .getAsJsonObject("parametri")
                .getAsJsonObject("massimo")
                .get("valore")
                .getAsInt();
      } catch (final IOException e) {
        throw new IllegalStateException("File trasporti USA non valido: " + e, e);
      }
    }
    return massimo;
  }

  static boolean acceso(
      final GameState data, final GamePlayer player, final StrategaInterruttori lever) {
    return Stratega.gioca(data, player)
        && ProPlusSettings.allianceOf(data, player)
            .map(a -> lever.acceso(data.getProperties(), a))
            .orElse(false);
  }

  // ======================================================================== pure rules

  /** The transports still allowed (pure). */
  static int ammessi(final int posseduti, final int massimo) {
    return Math.max(0, massimo - posseduti);
  }

  /** The empty transports the waiting troops fill, the last one also in part (pure). */
  static int riservati(final int caricoInAttesa, final int capacita, final int vuoti) {
    if (capacita <= 0 || caricoInAttesa <= 0) {
      return 0;
    }
    return Math.min(vuoti, (caricoInAttesa + capacita - 1) / capacita);
  }

  /** The cargo a full load of {@code transports} takes (pure). */
  static int portata(final Collection<Unit> transports) {
    return transports.stream()
        .mapToInt(t -> Math.max(0, t.getUnitAttachment().getTransportCapacity()))
        .sum();
  }

  // ======================================================================== the levers

  /** The new transports Hard may buy for {@code player}; no limit with the switch off. */
  static int acquistabili(final GameState data, @Nullable final GamePlayer player) {
    if (player == null
        || data == null
        || !USA.equals(player.getName())
        || !acceso(data, player, StrategaInterruttori.TETTO_TRASPORTI_USA)) {
      return Integer.MAX_VALUE;
    }
    return ammessi(ForzaSbarco.trasporti(data, player).size(), massimo());
  }

  /**
   * Removes from {@code transports} (the ally's in {@code zone}, open to the bridge) the empty ones
   * the ally's own troops next to the zone fill. Switch off: nothing.
   */
  static void riserva(
      final GameState data,
      final GamePlayer uk,
      final GamePlayer us,
      final Territory zone,
      final List<Unit> transports) {
    if (!acceso(data, uk, StrategaInterruttori.PRECEDENZA_USA_PONTE)) {
      return;
    }
    int load = 0;
    for (final Territory t : data.getMap().getNeighbors(zone, Matches.territoryIsLand())) {
      for (final Unit u :
          t.getMatches(
              Matches.unitIsOwnedBy(us)
                  .and(Matches.unitIsLand())
                  .and(Matches.unitIsNotInfrastructure())
                  .and(Matches.unitIsAaForAnything().negate()))) {
        load += Math.max(0, u.getUnitAttachment().getTransportCost());
      }
    }
    final List<Unit> empty = transports.stream().filter(t -> !t.isTransporting()).toList();
    if (empty.isEmpty()) {
      return;
    }
    final int n =
        riservati(load, empty.get(0).getUnitAttachment().getTransportCapacity(), empty.size());
    transports.removeAll(empty.subList(0, n));
  }
}
