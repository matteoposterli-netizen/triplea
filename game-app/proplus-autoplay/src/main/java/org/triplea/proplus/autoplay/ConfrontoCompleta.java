package org.triplea.proplus.autoplay;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.triplea.proplus.autoplay.RiepilogoGenerale.Game;

/**
 * Step PARTITA COMPLETA: games played until an alliance wins (--fino-a-vittoria). Per game: winner
 * or "stallo", round of the victory, duration, seconds per round in the bands R1-R12, R13-R24,
 * R25-R36 and R37+, VC every 4 rounds, income and army (TUV) per nation every 4 rounds, fallen
 * capitals with their round; at the end the CI time of a run of 60 complete games. Written only
 * when a game has {@code parametri.fino_a_vittoria}.
 */
final class ConfrontoCompleta {
  private ConfrontoCompleta() {}

  /** Bands of the seconds per round: first and last round (0 = no limit). */
  static final int[][] BANDS = {{1, 12}, {13, 24}, {25, 36}, {37, 0}};

  /** Run of 60 games, at most 20 jobs at a time (the free limit of concurrent jobs). */
  static final int RUN_GAMES = 60;

  static final int PARALLEL = 20;

  /** Step R4: per-game sections only up to this many games. */
  static final int MAX_DETAIL = 12;

  /** Step R4 (point 0): the reading of the XML, first end of round with the condition met. */
  private static String xmlText(final JsonObject json) {
    if (!json.has("vittoria") || !json.getAsJsonObject("vittoria").has("lettura_xml")) {
      return "-";
    }
    final List<String> parts = new ArrayList<>();
    for (final var e : json.getAsJsonObject("vittoria").getAsJsonObject("lettura_xml").entrySet()) {
      if (e.getValue().getAsInt() > 0) {
        parts.add(Riepilogo.allianceLabel(e.getKey()) + " R" + e.getValue().getAsInt());
      }
    }
    return parts.isEmpty() ? "mai" : String.join("; ", parts);
  }

  static void write(final StringBuilder md, final List<Game> games, final List<String> alliances) {
    final List<Game> complete =
        games.stream()
            .filter(g -> g.json() != null)
            .filter(
                g -> {
                  final JsonObject p = g.json().getAsJsonObject("parametri");
                  return p.has("fino_a_vittoria") && p.get("fino_a_vittoria").getAsBoolean();
                })
            .toList();
    if (complete.isEmpty()) {
      return;
    }
    md.append(
"""

## Partite complete (fino alla vittoria)

""");
    md.append(
        "Vittoria = condizioni dei trigger di vittoria della mappa vere a fine round per "
            + Vittoria.ROUNDS_HELD
            + " round interi dopo il primo (Asse: 8 VC d'Europa e una capitale propria; Alleati:"
            + " Berlino e Roma e una capitale propria), controllate dall'autoplay: il motore non"
            + " chiude mai la partita su questa mappa (il messaggio di vittoria del trigger non e'"
            + " in notifications.properties). Stallo = tetto di round o minuti senza vincitore"
            + " (non un errore). s/round = somma dei passi del round (tutte le nazioni).\n\n");
    md.append(
        "| Partita | Esito | Round vittoria | Lettura XML (round) | Round giocati | Durata |"
            + " Condizione vera (round) |");
    for (final int[] b : BANDS) {
      md.append(" s/round ").append(bandLabel(b)).append(" |");
    }
    md.append("\n|---|---|---|---|---|---|---|");
    for (final int[] ignored : BANDS) {
      md.append("---|");
    }
    md.append('\n');
    for (final Game g : complete) {
      final JsonObject j = g.json();
      final JsonObject outcome = j.getAsJsonObject("esito");
      md.append("| ")
          .append(g.folder())
          .append(" | ")
          .append(RiepilogoGenerale.text(outcome, "testo"))
          .append(" | ")
          .append(outcome.has("round_vittoria") ? outcome.get("round_vittoria").getAsString() : "-")
          .append(" | ")
          .append(xmlText(j))
          .append(" | ")
          .append(j.get("round_giocati").getAsInt())
          .append(" | ")
          .append(Riepilogo.duration(j.get("durata_s").getAsLong()))
          .append(" | ")
          .append(conditionText(j, alliances))
          .append(" |");
      for (final int[] b : BANDS) {
        md.append(' ').append(bandMean(j, b)).append(" |");
      }
      md.append('\n');
    }

    // step R4: the tables per configuration
    try {
      ConfrontoR4.write(md, games, alliances);
    } catch (final RuntimeException e) {
      md.append("\n(tabelle per configurazione non scritte: ").append(e).append(")\n");
    }
    // step R5: the subsection "R5"
    try {
      ConfrontoR5.write(md, games, alliances);
    } catch (final RuntimeException e) {
      md.append("\n(tabelle R5 non scritte: ").append(e).append(")\n");
    }
    // step R6: the subsection "R6"
    // step R6b: the subsection "R6b" (with R6's rows next to them) instead of "R6"
    if (ConfrontoR6b.applicabile(games)) {
      try {
        ConfrontoR6b.write(md, games, alliances);
      } catch (final RuntimeException e) {
        md.append("\n(tabelle R6b non scritte: ").append(e).append(")\n");
      }
    } else {
      try {
        ConfrontoR6.write(md, games, alliances);
      } catch (final RuntimeException e) {
        md.append("\n(tabelle R6 non scritte: ").append(e).append(")\n");
      }
    }
    // step P1: the task mechanism of the USA
    if (ConfrontoP1.applicabile(games)) {
      try {
        ConfrontoP1.write(md, games, alliances);
      } catch (final RuntimeException e) {
        md.append("\n(tabelle P1 non scritte: ").append(e).append(")\n");
      }
    }
    // step P2: the alliance level (direction, shared bridgehead, the UK's task)
    if (ConfrontoP2.applicabile(games)) {
      try {
        ConfrontoP2.write(md, games, alliances);
      } catch (final RuntimeException e) {
        md.append("\n(tabelle P2 non scritte: ").append(e).append(")\n");
      }
    }
    // step P3: the UK's city held and the bridgehead weight
    if (ConfrontoP3.applicabile(games)) {
      try {
        ConfrontoP3.write(md, games, alliances);
      } catch (final RuntimeException e) {
        md.append("\n(tabelle P3 non scritte: ").append(e).append(")\n");
      }
    }
    // step ALLEATI FORTI: F1 (Alleati forti) against F0 (Alleati consigliati), Axis G90R
    if (ConfrontoForti.applicabile(games)) {
      try {
        ConfrontoForti.write(md, games);
      } catch (final RuntimeException e) {
        md.append("\n(tabelle Alleati forti non scritte: ").append(e).append(")\n");
      }
    }
    // step P16: Germany fast and the war on Russia from round 3 (G0, G70, G90, GR, G70R, G90R)
    if (ConfrontoP16.applicabile(games)) {
      try {
        ConfrontoP16.write(md, games);
      } catch (final RuntimeException e) {
        md.append("\n(tabelle P16 non scritte: ").append(e).append(")\n");
      }
    }
    // step P15: Russia and Ukraine, 2x2 design (A contrattacco, B presidio)
    if (ConfrontoP15.applicabile(games)) {
      try {
        ConfrontoP15.write(md, games);
      } catch (final RuntimeException e) {
        md.append("\n(tabelle P15 non scritte: ").append(e).append(")\n");
      }
    }
    // step PV1: the three Allied corrections, pv1 against base (and the ablations)
    if (ConfrontoPv1.applicabile(games)) {
      try {
        ConfrontoPv1.write(md, games);
      } catch (final RuntimeException e) {
        md.append("\n(tabelle PV1 non scritte: ").append(e).append(")\n");
      }
    }
    // step P14: aerei_corretti per alliance (2x2), the diagnostics
    if (ConfrontoP14.applicabile(games)
        && !ConfrontoPv1.applicabile(games)
        && !ConfrontoP15.applicabile(games)
        && !ConfrontoP16.applicabile(games)
        && !ConfrontoForti.applicabile(games)) {
      try {
        ConfrontoP14.write(md, games);
      } catch (final RuntimeException e) {
        md.append("\n(tabelle P14 non scritte: ").append(e).append(")\n");
      }
    }
    // step P13: three levers in a factorial design, the references r0 / r1
    if (ConfrontoP13.applicabile(games)) {
      try {
        ConfrontoP13.write(md, games);
      } catch (final RuntimeException e) {
        md.append("\n(tabelle P13 non scritte: ").append(e).append(")\n");
      }
    }
    // step P12: Italy's four levers in all combinations, against H and F
    if (ConfrontoP12.applicabile(games)) {
      try {
        ConfrontoP12.write(md, games);
      } catch (final RuntimeException e) {
        md.append("\n(tabelle P12 non scritte: ").append(e).append(")\n");
      }
    }
    // step P11: the Allies' recommended combination against the Axis of Hard
    if (ConfrontoP11.applicabile(games)) {
      try {
        ConfrontoP11.write(md, games);
      } catch (final RuntimeException e) {
        md.append("\n(tabelle P11 non scritte: ").append(e).append(")\n");
      }
    }
    // step P9+P10: the concentrated bridge, the bridgeheads (every configuration)
    if (ConfrontoP9.applicabile(games)) {
      try {
        ConfrontoP9.write(md, games);
      } catch (final RuntimeException e) {
        md.append("\n(tabelle P9 non scritte: ").append(e).append(")\n");
      }
    }
    // step P7: no neutrals, the UK's bridgehead, the UK's troops ready (every configuration)
    if (ConfrontoP7.applicabile(games)
        && !ConfrontoP16.applicabile(games)
        && !ConfrontoForti.applicabile(games)) {
      try {
        ConfrontoP7.write(md, games);
      } catch (final RuntimeException e) {
        md.append("\n(tabelle P7 non scritte: ").append(e).append(")\n");
      }
    }
    // step P6: the concentrated US landing, Norway with exposed transports
    if (ConfrontoP6.applicabile(games)) {
      try {
        ConfrontoP6.write(md, games, alliances);
      } catch (final RuntimeException e) {
        md.append("\n(tabelle P6 non scritte: ").append(e).append(")\n");
      }
    }
    // step P5: the two levers (USA in proportion, escorted Norway)
    if (ConfrontoP5.applicabile(games)) {
      try {
        ConfrontoP5.write(md, games, alliances);
      } catch (final RuntimeException e) {
        md.append("\n(tabelle P5 non scritte: ").append(e).append(")\n");
      }
    }
    // step P4: the three indications to Hard
    if (ConfrontoP4.applicabile(games)) {
      try {
        ConfrontoP4.write(md, games, alliances);
      } catch (final RuntimeException e) {
        md.append("\n(tabelle P4 non scritte: ").append(e).append(")\n");
      }
    }
    // step R6c / R6b-bis: Italy's shuttle in convoy
    if (ConfrontoItalia.applicabile(games)) {
      try {
        ConfrontoItalia.write(md, games, alliances);
      } catch (final RuntimeException e) {
        md.append("\n(tabelle Italia non scritte: ").append(e).append(")\n");
      }
    }
    // one section per game only for small runs (200 games would be unreadable)
    for (final Game g : complete.size() <= MAX_DETAIL ? complete : List.<Game>of()) {
      final JsonObject j = g.json();
      final List<Integer> rounds = everyFour(j);
      md.append("\n### ").append(g.folder()).append("\n\n");
      md.append("VC (")
          .append(String.join(" / ", alliances.stream().map(Riepilogo::allianceLabel).toList()))
          .append(") e, per nazione, reddito / TUV ogni 4 round:\n\n| Nazione |");
      rounds.forEach(r -> md.append(" R").append(r).append(" |"));
      md.append("\n|---|");
      rounds.forEach(r -> md.append("---|"));
      md.append("\n| **VC** |");
      for (final int r : rounds) {
        final JsonObject round = roundOf(j, r);
        md.append(' ')
            .append(
                String.join(
                    " / ",
                    alliances.stream()
                        .map(
                            a ->
                                round != null && round.getAsJsonObject("vc").has(a)
                                    ? round
                                        .getAsJsonObject("vc")
                                        .getAsJsonObject(a)
                                        .get("numero")
                                        .getAsString()
                                    : "-")
                        .toList()))
            .append(" |");
      }
      md.append('\n');
      for (final String nation : nations(j, alliances)) {
        md.append("| ").append(nation).append(" |");
        for (final int r : rounds) {
          final JsonObject round = roundOf(j, r);
          final JsonObject n =
              round == null ? null : round.getAsJsonObject("nazioni").getAsJsonObject(nation);
          md.append(' ')
              .append(n == null ? "-" : value(n, "reddito") + " / " + value(n, "tuv"))
              .append(" |");
        }
        md.append('\n');
      }
      md.append("\nCapitali cadute: ").append(capitals(j)).append('\n');
    }

    // CI time of a run of complete games: waves of PARALLEL jobs, each as long as its slowest game
    final List<Long> durations =
        complete.stream().map(g -> g.json().get("durata_s").getAsLong()).sorted().toList();
    final double mean = durations.stream().mapToLong(Long::longValue).average().orElse(0);
    final long max = durations.get(durations.size() - 1);
    final int waves = (RUN_GAMES + PARALLEL - 1) / PARALLEL;
    md.append("\nStima per una run di ")
        .append(RUN_GAMES)
        .append(" partite complete (")
        .append(PARALLEL)
        .append(" in parallelo, ")
        .append(waves)
        .append(" ondate, +2 min per job tra JDK e kit): durata media ")
        .append(Riepilogo.duration(Math.round(mean)))
        .append(", massima ")
        .append(Riepilogo.duration(max))
        .append(" ⇒ tempo di CI tra ")
        .append(minutes(waves * (mean + 120)))
        .append(" (media) e ")
        .append(minutes(waves * (max + 120)))
        .append(" (ondate lunghe come la piu' lenta); minuti di runner ")
        .append(minutes(RUN_GAMES * (mean + 120)))
        .append(".\n");
  }

  static String bandLabel(final int[] band) {
    return band[1] == 0 ? "R" + band[0] + "+" : "R" + band[0] + "-R" + band[1];
  }

  /** Mean seconds per round of the band, from tempi.per_round_s ("-" without rounds). */
  static String bandMean(final JsonObject json, final int[] band) {
    if (!json.has("tempi") || !json.getAsJsonObject("tempi").has("per_round_s")) {
      return "-";
    }
    final JsonObject perRound = json.getAsJsonObject("tempi").getAsJsonObject("per_round_s");
    double total = 0;
    int n = 0;
    for (final var e : perRound.entrySet()) {
      final int r = Integer.parseInt(e.getKey());
      if (r >= band[0] && (band[1] == 0 || r <= band[1]) && r <= lastPlayed(json)) {
        total += e.getValue().getAsDouble();
        n++;
      }
    }
    return n == 0 ? "-" : String.format(Locale.ROOT, "%.0f (%d)", total / n, n);
  }

  /** Last round in the summary (the round whose end decided the game). */
  private static int lastPlayed(final JsonObject json) {
    int last = 0;
    for (final JsonElement e : json.getAsJsonArray("round")) {
      last = Math.max(last, e.getAsJsonObject().get("round").getAsInt());
    }
    return last;
  }

  /** Rounds 4, 8, ... up to the last one played (always included). */
  static List<Integer> everyFour(final JsonObject json) {
    final int last = lastPlayed(json);
    final List<Integer> rounds = new ArrayList<>();
    for (int r = 4; r < last; r += 4) {
      rounds.add(r);
    }
    if (last > 0) {
      rounds.add(last);
    }
    return rounds;
  }

  private static JsonObject roundOf(final JsonObject json, final int round) {
    for (final JsonElement e : json.getAsJsonArray("round")) {
      if (e.getAsJsonObject().get("round").getAsInt() == round) {
        return e.getAsJsonObject();
      }
    }
    return null;
  }

  private static List<String> nations(final JsonObject json, final List<String> alliances) {
    final List<String> list = new ArrayList<>();
    for (final String a : alliances) {
      final var members = json.getAsJsonObject("alleanze").getAsJsonArray(a);
      if (members != null) {
        members.forEach(m -> list.add(m.getAsString()));
      }
    }
    return list;
  }

  private static String value(final JsonObject o, final String key) {
    return o.has(key) ? o.get(key).getAsString() : "-";
  }

  private static String conditionText(final JsonObject json, final List<String> alliances) {
    if (!json.has("vittoria")) {
      return "-";
    }
    final JsonObject met = json.getAsJsonObject("vittoria").getAsJsonObject("condizione");
    final List<String> parts = new ArrayList<>();
    for (final String a : alliances) {
      if (met.has(a) && !met.getAsJsonArray(a).isEmpty()) {
        final List<String> rounds = new ArrayList<>();
        met.getAsJsonArray(a).forEach(r -> rounds.add(r.getAsString()));
        parts.add(Riepilogo.allianceLabel(a) + " " + String.join(",", rounds));
      }
    }
    return parts.isEmpty() ? "mai" : String.join("; ", parts);
  }

  private static String capitals(final JsonObject json) {
    final List<String> parts = new ArrayList<>();
    if (json.has("capitali")) {
      for (final JsonElement e : json.getAsJsonArray("capitali")) {
        final JsonObject c = e.getAsJsonObject();
        parts.add(
            "R"
                + c.get("round").getAsInt()
                + " "
                + c.get("territorio").getAsString()
                + " "
                + c.get("evento").getAsString()
                + " (ora di "
                + c.get("proprietario").getAsString()
                + ")");
      }
    }
    return parts.isEmpty() ? "nessuna" : String.join("; ", parts);
  }

  private static String minutes(final double seconds) {
    final long m = Math.round(seconds / 60);
    return m >= 60 ? String.format(Locale.ROOT, "%d h %02d min", m / 60, m % 60) : m + " min";
  }
}
