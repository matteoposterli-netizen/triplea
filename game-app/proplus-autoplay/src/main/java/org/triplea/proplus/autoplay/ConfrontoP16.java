package org.triplea.proplus.autoplay;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import javax.annotation.Nullable;
import org.triplea.proplus.autoplay.RiepilogoGenerale.Game;

/**
 * Step P16: the block {@code p16} of one game and the section "P16" of the general summary. Every
 * nation "Pro+ (Europe 1940)" with the two boxes (Axis = impegno + assedio, Allies = the 8
 * switches); the Axis adds germania_veloce (share Q 70 or 90) and/or guerra_russia_r3. Codes: G0
 * (none, the reference), G70, G90, GR, G70R, G90R.
 */
final class ConfrontoP16 {
  private ConfrontoP16() {}

  static final String VELOCE = "germania_veloce";
  static final String GUERRA = "guerra_russia_r3";
  static final List<String> CONFIG = List.of("G0", "G70", "G90", "GR", "G70R", "G90R");
  static final String GERMANIA = "Germans";
  static final String RUSSIA = "Russians";
  static final List<String> OVEST = MonitorP16.OVEST;
  static final int MAX_ROUND_QUOTA = 6;

  /** The code of the games of the step, else null. */
  @Nullable
  static String codice(final JsonObject json) {
    if (!json.has("parametri")
        || !json.getAsJsonObject("parametri").has("fino_a_vittoria")
        || !json.getAsJsonObject("parametri").get("fino_a_vittoria").getAsBoolean()) {
      return null;
    }
    final JsonObject p = json.getAsJsonObject("parametri");
    if (p.has("profilo_caselle")) {
      // step ALLEATI FORTI: games with the profile boxes belong to ConfrontoForti
      return null;
    }
    final JsonObject tipi = p.has("tipi") ? p.getAsJsonObject("tipi") : new JsonObject();
    for (final String alliance : List.of("Axis", "Allies")) {
      if (!tipi.has(alliance)
          || !AutoplayOptions.EUROPA1940.equals(tipi.get(alliance).getAsString())) {
        return null;
      }
    }
    if (!ConfrontoP12.accesi(json, "Allies").isEmpty()) {
      return null;
    }
    // every game of the step carries the share (the reference G0 too): its marker
    if (!p.has("quota_veloce")) {
      return null;
    }
    final Set<String> axis = new TreeSet<>(ConfrontoP12.accesi(json, "Axis"));
    // step P16b: the reference written explicitly (impegno + assedio) instead of through the box
    axis.remove("impegno");
    axis.remove("assedio");
    final boolean fast = axis.remove(VELOCE);
    final boolean war = axis.remove(GUERRA);
    if (!axis.isEmpty()) {
      return null;
    }
    if (!fast && !war) {
      return "G0";
    }
    return "G" + (fast ? String.valueOf(Math.round(quota(p))) : "") + (war ? "R" : "");
  }

  private static double quota(final JsonObject p) {
    if (p.has("quota_veloce") && p.getAsJsonObject("quota_veloce").has("Axis")) {
      return p.getAsJsonObject("quota_veloce").get("Axis").getAsDouble();
    }
    return 70;
  }

  static boolean applicabile(final List<Game> games) {
    return games.stream().anyMatch(g -> g.json() != null && codice(g.json()) != null);
  }

  // ============================================================================== block

  /** The block {@code p16} of one game (after the block p13 of the same game). */
  static JsonObject blocco(final JsonObject json) {
    final JsonObject o = new JsonObject();
    final String code = codice(json);
    o.addProperty("configurazione", code == null ? "" : code);
    final JsonObject p13 = sub(json, "p13");
    o.add(
        "cadute",
        p13 != null && p13.has("cadute")
            ? p13.getAsJsonObject("cadute").deepCopy()
            : new JsonObject());
    final JsonArray rounds = json.has("round") ? json.getAsJsonArray("round") : new JsonArray();
    final Map<Integer, JsonObject> perRound = new TreeMap<>();
    for (final JsonElement e : rounds) {
      final JsonObject r = e.getAsJsonObject();
      if (r.has("round")) {
        perRound.put(r.get("round").getAsInt(), r);
      }
    }
    final JsonObject perse = new JsonObject();
    final Map<String, Boolean> wasAxis = new LinkedHashMap<>();
    double income = 0;
    int incomeN = 0;
    JsonObject last = null;
    for (final var e : perRound.entrySet()) {
      final int round = e.getKey();
      final JsonObject r = e.getValue();
      final JsonObject p16 = sub(r, "p16");
      if (p16 != null) {
        last = p16;
        if (round == 4 || round == 6) {
          o.addProperty("tedeschi_est_r" + round, num(p16, "tedeschi_est"));
          o.addProperty("veloci_est_r" + round, num(p16, "tedeschi_est_veloci"));
        }
        if (round == 6) {
          o.addProperty("russi_r6", num(p16, "russi"));
        }
        final JsonObject own = sub(p16, "proprietari");
        if (own != null) {
          for (final String t : OVEST) {
            final boolean axis = asse(s(own, t));
            final boolean before = wasAxis.getOrDefault(t, false);
            if (!perse.has(t) && before && !axis) {
              perse.addProperty(t, round);
            }
            wasAxis.put(t, before || axis);
          }
        }
      }
      final JsonObject p4 = sub(r, "p4");
      final JsonObject army = p4 == null ? null : sub(p4, "esercito_tuv");
      if (army != null && round == 6) {
        o.addProperty("tuv_tedesco_r6", num(army, GERMANIA));
      }
      if (round >= 3 && round <= 6) {
        final JsonObject nations = sub(r, "nazioni");
        final JsonObject de = nations == null ? null : sub(nations, GERMANIA);
        if (de != null && de.has("reddito")) {
          income += num(de, "reddito");
          incomeN++;
        }
      }
    }
    o.add("perse_ovest", perse);
    if (incomeN > 0) {
      o.addProperty("reddito_tedesco_r3_r6", income / incomeN);
    }
    if (last != null) {
      o.addProperty("guerra_germania_round", num(last, "guerra_germania_round"));
      o.addProperty("guerra_germania_da", s(last, "guerra_germania_da"));
      o.addProperty("guerra_italia_round", num(last, "guerra_italia_round"));
      o.addProperty("guerra_italia_da", s(last, "guerra_italia_da"));
    }
    // the levers' register: per round the share reached and the threat
    final JsonObject quote = new JsonObject();
    final JsonObject minacce = new JsonObject();
    final Map<String, Double> reg = new LinkedHashMap<>();
    for (final JsonElement e : ConfrontoR3a.registro(json)) {
      final JsonObject d = e.getAsJsonObject();
      if (!"decisione".equals(s(d, "riga")) || !s(d, "tipo").startsWith("p16_")) {
        continue;
      }
      final String c = s(d, "scelta");
      final JsonObject par = d.has("parametri") ? d.getAsJsonObject("parametri") : new JsonObject();
      final int round = d.has("round") ? d.get("round").getAsInt() : 0;
      reg.merge("righe_" + c, 1.0, Double::sum);
      if (c.startsWith("P16_VELOCE")) {
        final String k = "R" + round;
        if (!quote.has(k)) {
          quote.addProperty(k, num(par, "quota_realizzata_pct"));
          minacce.addProperty(k, !"P16_VELOCE".equals(c));
          reg.merge("pu_difesa", num(par, "pu_difesa"), Double::sum);
          reg.merge("pu_veloci", num(par, "pu_veloci"), Double::sum);
          reg.merge("pu_terra", num(par, "pu_terra"), Double::sum);
        }
      }
      if ("P16_GUERRA_VIETATA".equals(c)) {
        reg.merge("vietate_" + s(par, "nazione"), 1.0, Double::sum);
      }
      if ("P16_GUERRA_DECADUTA".equals(c)) {
        reg.merge("decadute_" + s(par, "motivo"), 1.0, Double::sum);
      }
    }
    o.add("quota_per_round", quote);
    o.add("minaccia_per_round", minacce);
    final JsonObject r = new JsonObject();
    reg.forEach(r::addProperty);
    o.add("registro", r);
    return o;
  }

  private static boolean asse(final String owner) {
    return GERMANIA.equals(owner) || "Italians".equals(owner) || "Neutral_Axis".equals(owner);
  }

  // ============================================================================== section

  static void write(final StringBuilder md, final List<Game> games) {
    final Map<String, List<JsonObject>> by = new TreeMap<>();
    final Map<String, int[]> invalid = new TreeMap<>();
    for (final Game g : games) {
      if (g.json() == null) {
        continue;
      }
      final String code = codice(g.json());
      if (code == null) {
        continue;
      }
      final JsonObject b = sub(g.json(), "p16");
      if (b == null || !ConfrontoP12.valida(g.json())) {
        invalid.computeIfAbsent(code, k -> new int[1])[0]++;
        continue;
      }
      b.addProperty("vincitore", ConfrontoP12.vincitore(g.json()));
      b.addProperty("stallo", s(g.json(), "stato").startsWith("stallo"));
      final JsonObject esito = sub(g.json(), "esito");
      b.addProperty(
          "round_vittoria",
          esito != null && esito.has("round_vittoria") && !esito.get("round_vittoria").isJsonNull()
              ? esito.get("round_vittoria").getAsInt()
              : 0);
      final JsonObject par = sub(g.json(), "parametri");
      b.addProperty(
          "round_max", par != null && par.has("round_max") ? par.get("round_max").getAsInt() : 0);
      by.computeIfAbsent(code, k -> new ArrayList<>()).add(b);
    }
    if (by.isEmpty() && invalid.isEmpty()) {
      return;
    }
    final List<String> codes = new ArrayList<>(CONFIG);
    by.keySet().stream().filter(c -> !codes.contains(c)).forEach(codes::add);
    md.append(
"""


### P16

""");
    md.append(
        "Step P16: tutte le nazioni \"Pro+ (Europe 1940)\" (Asse consigliato = impegno + assedio,"
            + " Alleati consigliati a 8 interruttori); l'Asse aggiunge germania_veloce (G70, G90 ="
            + " quota Q) e/o guerra_russia_r3 (R). Valide = completate o in stallo; errori = senza"
            + " riepilogo valido. Confronti dichiarati: Fisher esatto contro G0, soglia 0,01 (5"
            + " confronti). Tedeschi a est = unita' tedesche di terra nei territori"
            + " originariamente russi (definizione di MonitorP13).\n\n");
    md.append(
        "| Config | Valide | Stalli | Errori | Vittorie Asse | p contro G0 | Mosca <= R10 |"
            + " Leningrado round medio (cadute) | Mosca round medio (cadute) | Tedeschi a est R4"
            + " / R6 | di cui veloci R4 / R6 | Russi R6 | Berlino / W. Germany / Parigi perse <="
            + " R10 | TUV tedesco R6 | Reddito tedesco R3-R6 | Quota veloce R1-R6 senza minaccia"
            + " | Turni con minaccia R1-R6 | Round guerra tedesca alla Russia (media) |\n");
    md.append("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|\n");
    final List<JsonObject> ref = by.getOrDefault("G0", List.of());
    for (final String c : codes) {
      final List<JsonObject> l = by.getOrDefault(c, List.of());
      md.append("| ")
          .append(c)
          .append(" | ")
          .append(l.size())
          .append(" | ")
          .append(count(l, b -> b.get("stallo").getAsBoolean()))
          .append(" | ")
          .append(invalid.getOrDefault(c, new int[1])[0])
          .append(" | ")
          .append(frac(l, ConfrontoP14::axisWin))
          .append(" | ")
          .append(
              "G0".equals(c) || l.isEmpty() || ref.isEmpty()
                  ? "-"
                  : ConfrontoR5.pText(
                      ConfrontoR4.fisher(
                          count(l, ConfrontoP14::axisWin),
                          l.size(),
                          count(ref, ConfrontoP14::axisWin),
                          ref.size())))
          .append(" | ")
          .append(frac(l, b -> ConfrontoP14.entro(b, "Mosca", 10)))
          .append(" | ")
          .append(f(meanIf(l, b -> caduta(b, "Leningrado") > 0, b -> caduta(b, "Leningrado"))))
          .append(" (")
          .append(count(l, b -> caduta(b, "Leningrado") > 0))
          .append(") | ")
          .append(f(meanIf(l, b -> caduta(b, "Mosca") > 0, b -> caduta(b, "Mosca"))))
          .append(" (")
          .append(count(l, b -> caduta(b, "Mosca") > 0))
          .append(") | ")
          .append(f(mean(l, "tedeschi_est_r4")))
          .append(" / ")
          .append(f(mean(l, "tedeschi_est_r6")))
          .append(" | ")
          .append(f(mean(l, "veloci_est_r4")))
          .append(" / ")
          .append(f(mean(l, "veloci_est_r6")))
          .append(" | ")
          .append(f(mean(l, "russi_r6")))
          .append(" | ")
          .append(count(l, b -> persa(b, "Germany", 10)))
          .append(" / ")
          .append(count(l, b -> persa(b, "Western Germany", 10)))
          .append(" / ")
          .append(count(l, b -> persa(b, "France", 10)))
          .append(" | ")
          .append(f(mean(l, "tuv_tedesco_r6")))
          .append(" | ")
          .append(f(mean(l, "reddito_tedesco_r3_r6")))
          .append(" | ")
          .append(f(quotaMedia(l, 1, MAX_ROUND_QUOTA, false)))
          .append(" | ")
          .append(minacce(l, 1, MAX_ROUND_QUOTA))
          .append(" | ")
          .append(
              f(
                  meanIf(
                      l,
                      b -> num(b, "guerra_germania_round") > 0,
                      b -> num(b, "guerra_germania_round"))))
          .append(" |\n");
    }
    if (by.values().stream().flatMap(List::stream).anyMatch(b -> num(b, "round_max") > 16)) {
      writeLunga(md, codes, by, invalid);
    }
    md.append(
"""

#### La leva agisce? Quota veloce realizzata per round (media nei turni senza minaccia; tra parentesi i turni con minaccia)

| Config | R1 | R2 | R3 | R4 | R5 | R6 |
|---|---|---|---|---|---|---|
""");
    for (final String c : codes) {
      final List<JsonObject> l = by.getOrDefault(c, List.of());
      md.append("| ").append(c);
      for (int r = 1; r <= MAX_ROUND_QUOTA; r++) {
        md.append(" | ")
            .append(f(quotaMedia(l, r, r, false)))
            .append(" (")
            .append(minacce(l, r, r))
            .append(")");
      }
      md.append(" |\n");
    }
    md.append(
"""

#### Guerra tedesca e italiana alla Russia (round della prima guerra, chi l'ha dichiarata = giocatore del passo)

| Config | Germania R1 | R2 | R3 | R4 | R5+ | mai | dichiarata dalla Russia | Italia prima della Germania | Vietate (Germania / Italia) | Regola decaduta (righe) |
|---|---|---|---|---|---|---|---|---|---|---|
""");
    for (final String c : codes) {
      final List<JsonObject> l = by.getOrDefault(c, List.of());
      md.append("| ").append(c);
      for (int r = 1; r <= 4; r++) {
        final int rr = r;
        md.append(" | ").append(count(l, b -> (int) num(b, "guerra_germania_round") == rr));
      }
      md.append(" | ")
          .append(count(l, b -> num(b, "guerra_germania_round") >= 5))
          .append(" | ")
          .append(count(l, b -> num(b, "guerra_germania_round") == 0))
          .append(" | ")
          .append(count(l, b -> RUSSIA.equals(s(b, "guerra_germania_da"))))
          .append(" | ")
          .append(
              count(
                  l,
                  b ->
                      num(b, "guerra_italia_round") > 0
                          && (num(b, "guerra_germania_round") == 0
                              || num(b, "guerra_italia_round") < num(b, "guerra_germania_round"))))
          .append(" | ")
          .append((long) sum(l, "vietate_" + GERMANIA))
          .append(" / ")
          .append((long) sum(l, "vietate_Italians"))
          .append(" | ")
          .append(decadute(l))
          .append(" |\n");
    }
  }

  /** The mean share reached in rounds {@code from..to} of the turns with (or without) a threat. */
  private static double quotaMedia(
      final List<JsonObject> l, final int from, final int to, final boolean threat) {
    double s = 0;
    int n = 0;
    for (final JsonObject b : l) {
      final JsonObject q = sub(b, "quota_per_round");
      final JsonObject m = sub(b, "minaccia_per_round");
      if (q == null || m == null) {
        continue;
      }
      for (int r = from; r <= to; r++) {
        final String k = "R" + r;
        if (q.has(k) && m.has(k) && m.get(k).getAsBoolean() == threat) {
          s += q.get(k).getAsDouble();
          n++;
        }
      }
    }
    return n == 0 ? Double.NaN : s / n;
  }

  private static int minacce(final List<JsonObject> l, final int from, final int to) {
    int n = 0;
    for (final JsonObject b : l) {
      final JsonObject m = sub(b, "minaccia_per_round");
      if (m == null) {
        continue;
      }
      for (int r = from; r <= to; r++) {
        if (m.has("R" + r) && m.get("R" + r).getAsBoolean()) {
          n++;
        }
      }
    }
    return n;
  }

  private static String decadute(final List<JsonObject> l) {
    final Map<String, Double> m = new TreeMap<>();
    for (final JsonObject b : l) {
      final JsonObject r = sub(b, "registro");
      if (r != null) {
        r.entrySet().stream()
            .filter(e -> e.getKey().startsWith("decadute_"))
            .forEach(
                e ->
                    m.merge(
                        e.getKey().substring("decadute_".length()),
                        e.getValue().getAsDouble(),
                        Double::sum));
      }
    }
    if (m.isEmpty()) {
      return "0";
    }
    final StringBuilder sb = new StringBuilder();
    m.forEach(
        (k, v) ->
            sb.append(sb.length() == 0 ? "" : ", ").append(k).append(' ').append(v.longValue()));
    return sb.toString();
  }

  // ================================================================================ helpers

  /**
   * Step P16b: the confirmation played to the end (cap above 16 rounds). Declared comparisons: G90
   * and G90R against G0, Fisher exact, threshold 0.025 (two comparisons); G90R against G90 only
   * descriptive. A game at the cap (stallo) is nobody's win.
   */
  private static void writeLunga(
      final StringBuilder md,
      final List<String> codes,
      final Map<String, List<JsonObject>> by,
      final Map<String, int[]> invalid) {
    md.append(
"""

#### P16b: partite lunghe (fino alla vittoria)

Vittoria = condizione della mappa tenuta un round intero (lettura delle note); stallo = tetto di round o minuti senza vincitore (non e' una vittoria di nessuno). Fisher esatto contro G0, soglia 0,025 (G90, G90R); G90R contro G90 solo descrittivo.

| Config | Valide | Stalli | Errori | Vittorie Asse | Vittorie Alleati | p contro G0 | Asse entro R16 | Round medio vittoria Asse | Round medio vittoria (tutte) | Mosca <= R10 | Mosca <= R14 | Roma cade (round medio) | Berlino cade (round medio) |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
""");
    final List<JsonObject> ref = by.getOrDefault("G0", List.of());
    for (final String c : codes) {
      final List<JsonObject> l = by.getOrDefault(c, List.of());
      if (l.isEmpty() && !invalid.containsKey(c)) {
        continue;
      }
      final String p;
      if ("G0".equals(c) || l.isEmpty() || ref.isEmpty()) {
        p = "-";
      } else {
        p =
            ConfrontoR5.pText(
                ConfrontoR4.fisher(
                    count(l, ConfrontoP14::axisWin),
                    l.size(),
                    count(ref, ConfrontoP14::axisWin),
                    ref.size()));
      }
      md.append("| ")
          .append(c)
          .append(" | ")
          .append(l.size())
          .append(" | ")
          .append(count(l, b -> b.get("stallo").getAsBoolean()))
          .append(" | ")
          .append(invalid.getOrDefault(c, new int[1])[0])
          .append(" | ")
          .append(frac(l, ConfrontoP14::axisWin))
          .append(" | ")
          .append(frac(l, ConfrontoP14::alliesWin))
          .append(" | ")
          .append(p)
          .append(" | ")
          .append(
              frac(
                  l,
                  b ->
                      ConfrontoP14.axisWin(b)
                          && num(b, "round_vittoria") > 0
                          && num(b, "round_vittoria") <= 16))
          .append(" | ")
          .append(
              f(
                  meanIf(
                      l,
                      b -> ConfrontoP14.axisWin(b) && num(b, "round_vittoria") > 0,
                      b -> num(b, "round_vittoria"))))
          .append(" | ")
          .append(f(meanIf(l, b -> num(b, "round_vittoria") > 0, b -> num(b, "round_vittoria"))))
          .append(" | ")
          .append(frac(l, b -> ConfrontoP14.entro(b, "Mosca", 10)))
          .append(" | ")
          .append(frac(l, b -> ConfrontoP14.entro(b, "Mosca", 14)))
          .append(" | ")
          .append(count(l, b -> caduta(b, "Roma") > 0))
          .append(" (")
          .append(f(meanIf(l, b -> caduta(b, "Roma") > 0, b -> caduta(b, "Roma"))))
          .append(") | ")
          .append(count(l, b -> caduta(b, "Berlino") > 0))
          .append(" (")
          .append(f(meanIf(l, b -> caduta(b, "Berlino") > 0, b -> caduta(b, "Berlino"))))
          .append(") |\n");
    }
    final List<JsonObject> g90 = by.getOrDefault("G90", List.of());
    final List<JsonObject> g90r = by.getOrDefault("G90R", List.of());
    if (!g90.isEmpty() && !g90r.isEmpty()) {
      md.append("\nG90R contro G90 (descrittivo): vittorie Asse ")
          .append(count(g90r, ConfrontoP14::axisWin))
          .append("/")
          .append(g90r.size())
          .append(" contro ")
          .append(count(g90, ConfrontoP14::axisWin))
          .append("/")
          .append(g90.size())
          .append(", Fisher p ")
          .append(
              ConfrontoR5.pText(
                  ConfrontoR4.fisher(
                      count(g90r, ConfrontoP14::axisWin),
                      g90r.size(),
                      count(g90, ConfrontoP14::axisWin),
                      g90.size())))
          .append(".\n");
    }
  }

  private static boolean persa(final JsonObject b, final String t, final int r) {
    final JsonObject k = sub(b, "perse_ovest");
    return k != null && k.has(t) && k.get(t).getAsInt() <= r;
  }

  private static int caduta(final JsonObject b, final String c) {
    final JsonObject k = b.has("cadute") ? b.getAsJsonObject("cadute") : new JsonObject();
    return k.has(c) ? k.get(c).getAsInt() : 0;
  }

  private static double sum(final List<JsonObject> l, final String k) {
    double s = 0;
    for (final JsonObject b : l) {
      s += num(sub(b, "registro"), k);
    }
    return s;
  }

  private static double mean(final List<JsonObject> l, final String k) {
    return meanIf(l, b -> b.has(k), b -> num(b, k));
  }

  private static double meanIf(
      final List<JsonObject> l,
      final Predicate<JsonObject> p,
      final ToDoubleFunction<JsonObject> v) {
    double s = 0;
    int n = 0;
    for (final JsonObject b : l) {
      if (p.test(b)) {
        s += v.applyAsDouble(b);
        n++;
      }
    }
    return n == 0 ? Double.NaN : s / n;
  }

  @Nullable
  private static JsonObject sub(@Nullable final JsonObject j, final String key) {
    return j != null
            && j.has(key)
            && j.get(key).isJsonObject()
            && !j.getAsJsonObject(key).has("errore")
        ? j.getAsJsonObject(key)
        : null;
  }

  private static double num(@Nullable final JsonObject o, final String k) {
    return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsDouble() : 0;
  }

  private static String s(@Nullable final JsonObject o, final String k) {
    return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
  }

  private static int count(final List<JsonObject> l, final Predicate<JsonObject> p) {
    return (int) l.stream().filter(p).count();
  }

  private static String frac(final List<JsonObject> l, final Predicate<JsonObject> p) {
    if (l.isEmpty()) {
      return "-";
    }
    final int n = count(l, p);
    return n + "/" + l.size() + " " + Math.round(100.0 * n / l.size()) + "%";
  }

  private static String f(final double v) {
    return Double.isNaN(v) ? "-" : String.format(Locale.ROOT, "%.1f", v).replace('.', ',');
  }
}
