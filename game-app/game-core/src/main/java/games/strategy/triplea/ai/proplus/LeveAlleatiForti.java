package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import javax.annotation.Nullable;

/**
 * Step ALLEATI FORTI (13/12, from Matteo's real game of 12/12): the data and the switches of two
 * Allied rules (data {@value #RESOURCE}, default off, turned on by the box "Alleati forti"): {@link
 * StrategaInterruttori#BOMBARDAMENTO_GERMANIA} ({@link BombardamentoGermania}: the USA and the UK
 * buy and keep bombers and bomb Germany's factories every round) and {@link
 * StrategaInterruttori#LENINGRADO_FORTEZZA} ({@link LeningradoFortezza}: Russia stacks at Novgorod
 * before the expected German attack and counterattacks isolated stacks). All off: nothing runs.
 */
public final class LeveAlleatiForti {
  private LeveAlleatiForti() {}

  public static final String RESOURCE = "proplus/strategia/alleati-forti.json";

  static final String TIPO_BOMBARDAMENTO = "forti_bombardamento";
  static final String TIPO_FORTEZZA = "forti_fortezza";
  static final String TIPO_CONTRATTACCO = "forti_contrattacco";

  static final List<StrategaInterruttori> LEVE =
      List.of(
          StrategaInterruttori.BOMBARDAMENTO_GERMANIA, StrategaInterruttori.LENINGRADO_FORTEZZA);

  private static final AtomicLong SEQ = new AtomicLong();

  /** One bombing nation: the bombers it keeps and the factory it places them in. */
  record Bombardiere(int minimi, String fabbrica) {}

  /** The data file. */
  record Config(
      Map<String, Boolean> diDefault,
      Map<String, Bombardiere> bombNazioni,
      List<String> bersagli,
      String bombTipo,
      String scortaTipo,
      int acquistoDalRound,
      int maxAcquistoTurno,
      int basiDalRound,
      int incursioniDalRound,
      double sogliaBase,
      double dannoMedio,
      int capacitaMinima,
      String fortezzaNazione,
      String fortezzaNemico,
      String fortezza,
      int fortezzaDal,
      int fortezzaAl,
      int distanzaRaccolta,
      int obiettivoUnita,
      double sogliaRitirata,
      List<String> tipiPiazzamento,
      int contrDistanza,
      double contrSoglia,
      double contrRapporto,
      double contrSufficiente,
      double contrSostegno) {

    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in =
            LeveAlleatiForti.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          cache =
              parse(
                  JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                      .getAsJsonObject());
        } catch (final IOException e) {
          throw new IllegalStateException("File dello step ALLEATI FORTI non valido: " + e, e);
        }
      }
      return cache;
    }

    static Config parse(final JsonObject o) {
      final Map<String, Boolean> def = new LinkedHashMap<>();
      v(o, "acceso_di_default")
          .getAsJsonObject()
          .entrySet()
          .forEach(e -> def.put(e.getKey(), e.getValue().getAsBoolean()));
      final JsonObject b = v(o, "bombardamento").getAsJsonObject();
      final Map<String, Bombardiere> nations = new LinkedHashMap<>();
      b.getAsJsonObject("nazioni")
          .entrySet()
          .forEach(
              e -> {
                final JsonObject n = e.getValue().getAsJsonObject();
                nations.put(
                    e.getKey(),
                    new Bombardiere(
                        n.get("bombardieri_minimi").getAsInt(), n.get("fabbrica").getAsString()));
              });
      final JsonObject f = v(o, "fortezza").getAsJsonObject();
      final JsonObject c = v(o, "contrattacco").getAsJsonObject();
      return new Config(
          Map.copyOf(def),
          Map.copyOf(nations),
          lista(b.get("bersagli")),
          b.get("bombardiere").getAsString(),
          b.get("scorta").getAsString(),
          b.get("acquisto_dal_round").getAsInt(),
          b.get("max_acquisto_turno").getAsInt(),
          b.get("basi_dal_round").getAsInt(),
          b.get("incursioni_dal_round").getAsInt(),
          b.get("soglia_base_pct").getAsDouble(),
          b.get("danno_medio").getAsDouble(),
          b.get("capacita_minima").getAsInt(),
          f.get("nazione").getAsString(),
          f.get("nemico").getAsString(),
          f.get("fortezza").getAsString(),
          f.get("dal_round").getAsInt(),
          f.get("al_round").getAsInt(),
          f.get("distanza_raccolta").getAsInt(),
          f.get("obiettivo_unita").getAsInt(),
          f.get("soglia_ritirata_pct").getAsDouble(),
          lista(f.get("tipi_piazzamento")),
          c.get("distanza_massima").getAsInt(),
          c.get("soglia_vittoria_pct").getAsDouble(),
          c.get("rapporto_tuv").getAsDouble(),
          c.get("vittoria_sufficiente_pct").getAsDouble(),
          c.get("sostegno_massimo").getAsDouble());
    }

    boolean diDefault(final StrategaInterruttori s) {
      return diDefault.getOrDefault(s.id(), false);
    }

    private static List<String> lista(final JsonElement e) {
      final List<String> out = new ArrayList<>();
      e.getAsJsonArray().forEach(x -> out.add(x.getAsString()));
      return List.copyOf(out);
    }

    private static JsonElement v(final JsonObject o, final String key) {
      final JsonElement e = o.get(key);
      return e.isJsonObject() && e.getAsJsonObject().has("valore")
          ? e.getAsJsonObject().get("valore")
          : e;
    }
  }

  // ================================================================================== switches

  /** Switch {@code s} is on for {@code player}'s alliance (strategist's nations only). */
  static boolean accesa(
      @Nullable final GameState data,
      @Nullable final GamePlayer player,
      final StrategaInterruttori s) {
    return LeveP13.accesa(data, player, s);
  }

  // ================================================================================ register

  static void registra(
      final GameState data,
      final GamePlayer player,
      final String tipo,
      final String codice,
      final String frase,
      final JsonObject parametri) {
    try {
      final int round = data.getSequence().getRound();
      RegistroDecisioni.scrivi(
          data,
          RegistroDecisioni.decisione(
              "R" + round + "-" + player.getName() + "-" + tipo + "-" + SEQ.incrementAndGet(),
              round,
              player.getName(),
              tipo,
              new JsonArray(),
              codice,
              codice,
              frase,
              parametri));
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] ALLEATI FORTI, registro: " + e);
    }
  }

  /** The register rows of the step of {@code type} (tests). */
  static List<JsonObject> righe(final GameState data, final String type) {
    final List<JsonObject> out = new ArrayList<>();
    for (final JsonObject o : RegistroDecisioni.righe(data)) {
      if (o.has("tipo") && type.equals(o.get("tipo").getAsString())) {
        out.add(o);
      }
    }
    return out;
  }

  static double r1(final double v) {
    return Math.round(v * 10) / 10.0;
  }
}
