package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.delegate.Matches;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * Step ORCHESTRATORE OVEST (21/12, Matteo: "ci vuole un orchestratore che faccia scattare le leve
 * opportune a seconda del contesto"): the phase of the Allies' western front, decided every round
 * for the nations of the data (the USA). Switch {@code orchestratore_ovest}, off, in no box; with
 * {@code sbarco_concentrato}.
 *
 * <ul>
 *   <li><b>SBARCO</b>: the network of landings (or Hard's rule without it) finds a landing in force
 *       this round: {@link SbarcoConcentrato} lands as before.
 *   <li><b>PRESSIONE</b> (otherwise): the troops idle at the ports board the empty transports (the
 *       shuttle of {@code minaccia_ovest}, own nation only), the force on board gathers in the safe
 *       zone of highest value (the gathering of {@link SbarcoConcentrato}) and NO landing after the
 *       wait is made: the loaded fleet is the threat. No new transport while many wait empty.
 *   <li>Check: after {@code round_verifica} rounds of pressure, if the Germans in {@code
 *       territori_ovest} did not grow by {@code crescita_minima}, the pressure does not work in
 *       this game and the landings after the wait are allowed again (the rule of
 *       sbarco_concentrato).
 * </ul>
 *
 * The defence of the bases stays with {@code presidio_alleato} (it already acts only when a base is
 * threatened). The United Kingdom is not touched. Every round writes the phase and why (tipo {@code
 * fronte_ovest}).
 */
public final class FronteOvest {
  private FronteOvest() {}

  public static final String RESOURCE = "proplus/strategia/fronte-ovest.json";
  static final String TIPO = "fronte_ovest";

  /** The phases. */
  enum Fase {
    /** No loaded force yet (the USA still neutral, or nothing on board): the clock waits. */
    PREPARAZIONE,
    PRESSIONE,
    SBARCO
  }

  record Config(
      List<String> nazioni,
      List<String> territoriOvest,
      List<String> basi,
      int roundVerifica,
      int crescitaMinima) {

    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = FronteOvest.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          cache =
              parse(
                  JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                      .getAsJsonObject());
        } catch (final IOException e) {
          throw new IllegalStateException(
              "File dello step ORCHESTRATORE OVEST non valido: " + e, e);
        }
      }
      return cache;
    }

    static Config parse(final JsonObject o) {
      final List<String> nations = new ArrayList<>();
      v(o, "nazioni").getAsJsonArray().forEach(e -> nations.add(e.getAsString()));
      final List<String> west = new ArrayList<>();
      v(o, "territori_ovest").getAsJsonArray().forEach(e -> west.add(e.getAsString()));
      final List<String> bases = new ArrayList<>();
      v(o, "basi").getAsJsonArray().forEach(e -> bases.add(e.getAsString()));
      final JsonObject p = o.getAsJsonObject("parametri");
      return new Config(
          List.copyOf(nations),
          List.copyOf(west),
          List.copyOf(bases),
          v(p, "round_verifica").getAsInt(),
          v(p, "crescita_minima").getAsInt());
    }

    private static JsonElement v(final JsonObject o, final String key) {
      final JsonElement e = o.get(key);
      return e.isJsonObject() && e.getAsJsonObject().has("valore")
          ? e.getAsJsonObject().get("valore")
          : e;
    }
  }

  /** The state across the rounds (in memory, as the other states of sbarco_concentrato). */
  static final class Stato {
    /** The round the current pressure started (-1: none). */
    int inizioPressione = -1;

    /** The Germans in the west when it started. */
    int tedeschiInizio;

    /** The phase of the last round decided (for the row). */
    @Nullable Fase ultima;

    /** The round of {@link #ultima}. */
    int roundFase = -1;

    /** The pressure's base zone chosen (inertia), null: none yet. */
    @Nullable String base;

    /** The transports held back from the landing after the wait this round. */
    int trattenuti;
  }

  /** {@code orchestratore_ovest} on for {@code player} (a nation of the data, played by Pro+). */
  static boolean attivo(final GameState data, @Nullable final GamePlayer player) {
    if (player == null || data == null || !Config.get().nazioni().contains(player.getName())) {
      return false;
    }
    return Stratega.gioca(data, player)
        && ProPlusSettings.allianceOf(data, player)
            .map(a -> StrategaInterruttori.ORCHESTRATORE_OVEST.acceso(data.getProperties(), a))
            .orElse(false);
  }

  /** The Germans' land units (no infrastructure) in the western territories of the data. */
  static int tedeschiOvest(final GameState data) {
    int n = 0;
    for (final String name : Config.get().territoriOvest()) {
      final Territory t = data.getMap().getTerritoryOrNull(name);
      if (t != null) {
        n +=
            t.getMatches(
                    u ->
                        "Germans".equals(u.getOwner().getName())
                            && Matches.unitIsLand().test(u)
                            && Matches.unitIsNotInfrastructure().test(u))
                .size();
      }
    }
    return n;
  }

  // ============================================================================== pure rules

  /**
   * Whether the pressure does not work (pure): {@code verifica} rounds or more of pressure and the
   * Germans in the west grew by less than {@code crescita}.
   */
  static boolean inefficace(
      final int inizio,
      final int round,
      final int tedeschiInizio,
      final int tedeschiOra,
      final int verifica,
      final int crescita) {
    return inizio >= 0 && round - inizio >= verifica && tedeschiOra - tedeschiInizio < crescita;
  }

  // ============================================================================== the base

  /** In the non-combat move: the pressure phase was decided this round. */
  static boolean inPressione(final GameState data, final Stato st) {
    return st.ultima == Fase.PRESSIONE && st.roundFase == data.getSequence().getRound();
  }

  /**
   * The zones of the bases where the loaded force waits in the pressure phase: next to an allied
   * base of the data, free, ranked by the weighted value of the important targets in reach next
   * turn (harbour included); the base already chosen first (inertia). Empty: none threatens a
   * target (the gathering of sbarco_concentrato then).
   */
  static Optional<SbarcoConcentrato.Raduno> base(
      final ProData proData, final List<Unit> onBoard, final Stato st) {
    if (onBoard.isEmpty()) {
      return Optional.empty();
    }
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Predicate<Territory> free = SbarcoConcentrato.libera(player);
    final Unit sample = onBoard.get(0);
    final int move = sample.getUnitAttachment().getMovement(player);
    final List<Territory> targets = new ArrayList<>();
    for (final Territory t : data.getMap().getTerritories()) {
      if (SbarcoConcentrato.bersaglioValido(player, t) && ReteSbarchi.importante(t)) {
        targets.add(t);
      }
    }
    final Map<Territory, Double> score = new LinkedHashMap<>();
    final Map<Territory, String> label = new HashMap<>();
    for (final String name : Config.get().basi()) {
      final Territory b = data.getMap().getTerritoryOrNull(name);
      if (b == null || !(b.isOwnedBy(player) || player.isAllied(b.getOwner()))) {
        continue;
      }
      for (final Territory z : data.getMap().getNeighbors(b, Matches.territoryIsWater())) {
        if (!free.test(z) || score.containsKey(z)) {
          continue;
        }
        final int reach = move + SbarcoConcentrato.bonusPorto(data, player, z, sample);
        final Map<Territory, Integer> dist =
            SbarcoConcentrato.distanze(data, List.of(z), reach, free);
        double s = 0;
        final List<String> names = new ArrayList<>();
        for (final Territory t : targets) {
          final boolean inReach =
              data.getMap().getNeighbors(t, Matches.territoryIsWater()).stream()
                  .anyMatch(dist::containsKey);
          if (inReach) {
            s += SbarcoConcentrato.valore(proData, player, t) * PressioneOvest.peso(t.getName());
            names.add(t.getName());
          }
        }
        if (s > 0) {
          score.put(z, s);
          label.put(
              z,
              String.format(
                  Locale.ROOT, "base %s (valore %.1f: %s)", name, s, String.join(", ", names)));
        }
      }
    }
    if (score.isEmpty()) {
      return Optional.empty();
    }
    final List<Territory> cands = new ArrayList<>(score.keySet());
    cands.sort(
        Comparator.comparingDouble((Territory z) -> -score.get(z))
            .thenComparing(Territory::getName));
    if (st.base != null) {
      cands.stream()
          .filter(z -> z.getName().equals(st.base))
          .findFirst()
          .ifPresent(
              z -> {
                cands.remove(z);
                cands.add(0, z);
              });
    }
    return Optional.of(new SbarcoConcentrato.Raduno(List.copyOf(cands), label));
  }

  // ============================================================================== the round

  /**
   * In the combat move, before the landings after the wait: whether they are allowed this round
   * (only when the pressure does not work).
   */
  static boolean sbarchiDopoAttesa(final GameState data, final Stato st) {
    final Config cfg = Config.get();
    return inefficace(
        st.inizioPressione,
        data.getSequence().getRound(),
        st.tedeschiInizio,
        tedeschiOvest(data),
        cfg.roundVerifica(),
        cfg.crescitaMinima());
  }

  /**
   * At the end of the combat move: the phase of the round ({@code sbarcato}: a landing was made),
   * the state updated, the row written.
   */
  static void fineCombattimento(
      final GameState data,
      final GamePlayer player,
      final Stato st,
      final boolean sbarcato,
      final int caricati,
      final int trattenuti,
      final List<String> bersagli) {
    final Config cfg = Config.get();
    final int round = data.getSequence().getRound();
    final int ted = tedeschiOvest(data);
    final boolean wasInefficace = sbarchiDopoAttesa(data, st);
    final Fase fase =
        sbarcato
            ? Fase.SBARCO
            : caricati == 0 && st.inizioPressione < 0 ? Fase.PREPARAZIONE : Fase.PRESSIONE;
    final JsonObject row = new JsonObject();
    row.addProperty("fase", fase.name());
    row.addProperty("tedeschi_ovest", ted);
    row.addProperty("trasporti_carichi", caricati);
    if (fase == Fase.PREPARAZIONE) {
      row.addProperty("perche", "nessuna forza a bordo: la pressione non e' ancora cominciata");
    } else if (fase == Fase.SBARCO) {
      st.inizioPressione = -1;
      final JsonArray b = new JsonArray();
      bersagli.forEach(b::add);
      row.add("bersagli", b);
    } else {
      if (st.inizioPressione < 0) {
        st.inizioPressione = round;
        st.tedeschiInizio = ted;
      }
      row.addProperty("pressione_dal_round", st.inizioPressione);
      row.addProperty("tedeschi_ovest_inizio", st.tedeschiInizio);
      row.addProperty("pressione_efficace", !wasInefficace);
      row.addProperty("trasporti_trattenuti_dallo_sbarco_dopo_attesa", trattenuti);
    }
    st.ultima = fase;
    st.roundFase = round;
    if (fase != Fase.PRESSIONE) {
      st.base = null;
    }
    IndicazioniP6.registra(
        data,
        player,
        TIPO,
        "FASE_" + fase.name(),
        fase == Fase.PREPARAZIONE
            ? "fronte ovest: nessuna forza carica ancora, si prepara (la verifica non parte)"
            : fase == Fase.SBARCO
                ? "fronte ovest: c'e' uno sbarco che si prende e si tiene, si sbarca"
                : wasInefficace
                    ? "fronte ovest: pressione da "
                        + (round - st.inizioPressione)
                        + " round senza tedeschi in piu' a ovest: tornano gli sbarchi dopo l'attesa"
                    : "fronte ovest: nessuno sbarco che tiene, la flotta carica resta una minaccia"
                        + " (niente sbarchi dopo l'attesa)",
        row);
  }
}
