package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.ProAttackWorth;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.delegate.Matches;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * ATTACCHI CONCENTRATI (30/12), switch {@code attacchi_concentrati}, in the Allies box, US and
 * British: when the mass advance waits, Hard still sends pieces of the force away. Two attacks are
 * dropped:
 *
 * <ol>
 *   <li>a strafe the own units do not win: Hard counts on the ally to finish, who almost never
 *       does;
 *   <li>a small detachment by land, out of a place that keeps most of its force, into a territory
 *       that is no capital nor victory city and that the enemy takes back.
 * </ol>
 */
final class AttacchiConcentrati {
  private AttacchiConcentrati() {}

  static final String RESOURCE = "proplus/strategia/attacchi-concentrati.json";
  static final String TIPO = "attacchi_concentrati";
  static final String LOGORAMENTO = "logoramento_senza_speranza";
  static final String DISTACCO = "distacco_piccolo";

  private static final Predicate<Unit> TERRA =
      Matches.unitIsLand()
          .and(Matches.unitIsInfrastructure().negate())
          .and(Matches.unitIsAaForAnything().negate());

  record Config(
      Set<String> nazioni,
      double sogliaVittoria,
      int distaccoMassimo,
      int forzaMinima,
      double quotaMassima,
      double sogliaRipresa) {
    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in =
            AttacchiConcentrati.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          final JsonObject o =
              JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                  .getAsJsonObject();
          final JsonObject p = o.getAsJsonObject("parametri");
          final Set<String> nations = new LinkedHashSet<>();
          o.getAsJsonObject("nazioni")
              .getAsJsonArray("valore")
              .forEach(e -> nations.add(e.getAsString()));
          cache =
              new Config(
                  nations,
                  valore(p, "soglia_vittoria_logoramento"),
                  (int) valore(p, "distacco_massimo"),
                  (int) valore(p, "forza_minima"),
                  valore(p, "quota_massima"),
                  valore(p, "soglia_ripresa"));
        } catch (final IOException e) {
          throw new IllegalStateException("File di " + TIPO + " non valido: " + e, e);
        }
      }
      return cache;
    }

    private static double valore(final JsonObject p, final String key) {
      return p.getAsJsonObject(key).get("valore").getAsDouble();
    }
  }

  static boolean attiva(final GameData data, final GamePlayer player) {
    return Config.get().nazioni().contains(player.getName())
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.ATTACCHI_CONCENTRATI);
  }

  /** What leaves a place: how many land units, out of how many. */
  record Partenza(int partono, int forza) {}

  /**
   * A small detachment (pure): at most {@code distaccoMassimo} land units in all, some of them out
   * of a place with a force, less than {@code quotaMassima} of it.
   */
  static boolean distacco(final List<Partenza> partenze, final Config c) {
    final int all = partenze.stream().mapToInt(Partenza::partono).sum();
    return all > 0
        && all <= c.distaccoMassimo()
        && partenze.stream()
            .anyMatch(
                p -> p.forza() >= c.forzaMinima() && p.partono() < c.quotaMassima() * p.forza());
  }

  /**
   * A capital or a victory city is worth a detachment even for one round: the Axis wins by holding
   * eight of them.
   */
  static boolean cittaChiave(final Territory t) {
    return TerritoryAttachment.get(t)
        .map(a -> a.isCapital() || a.getVictoryCity() > 0)
        .orElse(false);
  }

  /** Why Hard's planned attack is dropped, or empty. */
  static Optional<String> ferma(
      final ProData proData, final ProTerritory attack, final ProAttackWorth worth) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Territory t = attack.getTerritory();
    // an attack left without units is none: Hard forgets it on its own
    if (t.isWater() || attack.getUnits().isEmpty() || !attiva(data, player)) {
      return Optional.empty();
    }
    final Config c = Config.get();
    final Map<Territory, Integer> from = new LinkedHashMap<>();
    for (final Unit u : attack.getUnits()) {
      final Territory place = proData.getUnitTerritory(u);
      if (place != null && !place.isWater() && TERRA.test(u)) {
        from.merge(place, 1, Integer::sum);
      }
    }
    final List<Partenza> partenze =
        from.entrySet().stream()
            .map(
                e ->
                    new Partenza(
                        e.getValue(),
                        e.getKey().getMatches(TERRA.and(Matches.unitIsOwnedBy(player))).size()))
            .toList();
    final String why;
    // DIFESA CASA USA: whoever is next to the capital is attacked if it is worth it at all
    final boolean home = CasaUsa.attiva(data, player) && CasaUsa.casa(data, t);
    if (attack.isStrafing()) {
      why =
          worth.winPercentage()
                  < (home ? CasaUsa.Config.get().sogliaVittoria() : c.sogliaVittoria())
              ? LOGORAMENTO
              : null;
      if (home
          && why == null
          && worth.winPercentage() < c.sogliaVittoria()
          && !proData.isSimulation()) {
        CasaUsa.contrattacco(data, player, t, worth.winPercentage());
      }
    } else {
      why =
          !home
                  && attack.getAmphibAttackMap().isEmpty()
                  && worth.counterWinPercentage() >= c.sogliaRipresa()
                  && !cittaChiave(t)
                  && distacco(partenze, c)
              ? DISTACCO
              : null;
    }
    if (why == null) {
      return Optional.empty();
    }
    if (!proData.isSimulation()) {
      registra(data, player, attack, worth, from, why);
    }
    return Optional.of(why);
  }

  private static void registra(
      final GameData data,
      final GamePlayer player,
      final ProTerritory attack,
      final ProAttackWorth worth,
      final Map<Territory, Integer> from,
      final String why) {
    final JsonObject o = new JsonObject();
    o.addProperty("territorio", attack.getTerritory().getName());
    o.add("unita", TrasportiProtetti.perTipo(List.copyOf(attack.getUnits())));
    final JsonObject places = new JsonObject();
    from.forEach((p, n) -> places.addProperty(p.getName(), n));
    o.add("da", places);
    o.addProperty("anfibio", !attack.getAmphibAttackMap().isEmpty());
    o.addProperty("vittoria_pct", AlleatiR5.round1(worth.winPercentage()));
    if (!Double.isNaN(worth.counterWinPercentage())) {
      o.addProperty("ripresa_pct", AlleatiR5.round1(worth.counterWinPercentage()));
    }
    IndicazioniP6.registra(
        data,
        player,
        TIPO,
        LOGORAMENTO.equals(why) ? "LOGORAMENTO_FERMATO" : "DISTACCO_FERMATO",
        LOGORAMENTO.equals(why)
            ? "attacco che le proprie unita' non vincono: fermato"
            : "pochi pezzi via dalla forza verso un posto che l'Asse riprende: fermato",
        o);
  }
}
