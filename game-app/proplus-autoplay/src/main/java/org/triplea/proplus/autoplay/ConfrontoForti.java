package org.triplea.proplus.autoplay;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import javax.annotation.Nullable;
import org.triplea.proplus.autoplay.RiepilogoGenerale.Game;

/**
 * Step ALLEATI FORTI: the block {@code forti} of one game and the section "Alleati forti" of the
 * general summary. Every nation "Pro+ (Europe 1940)" with the profile boxes: Allies = "forti" (F1,
 * the box "Alleati forti") or "si" (F0, the box "Alleati consigliati", the control); the Axis plays
 * the recommended Axis of P16b (G90R). F2 = F0 + bombardamento_germania only (the fortress isolated
 * by difference with F1). The targets of the step: Norway Allied by round 5, the first US landing
 * of at least 6 units by round 6, Russians in Novgorod at rounds 4-5 (30), 2-4 raids per round on
 * Germany from round 5, the German repairs.
 */
final class ConfrontoForti {
  private ConfrontoForti() {}

  static final List<String> CONFIG = List.of("F0", "F1", "F2", "R25", "R33", "R50");

  /** Step RETE DI SBARCHI: the territories of the north (landings from England or northward). */
  static final Set<String> NORD =
      Set.of(
          "Normandy Bordeaux",
          "Holland Belgium",
          "Denmark",
          "Norway",
          "Western Germany",
          "Germany",
          "France");

  static final Set<String> ALLEATI = Set.of("British", "Americans", "Russians", "French");
  static final int SBARCO_MINIMO = 6;
  static final int NOVGOROD_OBIETTIVO = 30;
  static final int INCURSIONI_DAL = 5;
  static final int INCURSIONI_AL = 10;

  /** P16b G90R, the reference of the coordinator: Axis wins out of the valid games. */
  static final int RIF_VITTORIE = 94;

  static final int RIF_VALIDE = 150;

  /** The code of the games of the step, else null. */
  @Nullable
  static String codice(final JsonObject json) {
    final JsonObject p = sub(json, "parametri");
    if (p == null || !p.has("profilo_caselle")) {
      return null;
    }
    final JsonObject boxes = p.getAsJsonObject("profilo_caselle");
    final String allies = boxes.has("Allies") ? boxes.get("Allies").getAsString() : "";
    if ("forti".equalsIgnoreCase(allies)) {
      return "F1";
    }
    if (!"si".equalsIgnoreCase(allies)) {
      return null;
    }
    // step RETE DI SBARCHI: the base + rete_sbarchi, by hold threshold (R25, R33, R50)
    if (ConfrontoP12.accesi(json, "Allies").contains("rete_sbarchi")) {
      final JsonObject hold = sub(p, "rete_tenuta");
      final long pct =
          hold != null && hold.has("Allies") ? Math.round(hold.get("Allies").getAsDouble()) : 33;
      return "R" + pct;
    }
    // F2: "Alleati consigliati" + bombardamento_germania only (the fortress isolated by difference)
    return ConfrontoP12.accesi(json, "Allies").contains("bombardamento_germania") ? "F2" : "F0";
  }

  static boolean applicabile(final List<Game> games) {
    return games.stream().anyMatch(g -> g.json() != null && codice(g.json()) != null);
  }

  // ============================================================================== block

  /** The block {@code forti} of one game (after the blocks p13 and sbarchi of the same game). */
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
    final JsonObject raids = new JsonObject();
    double repairs = 0;
    double repairsTo14 = 0;
    int norway = 0;
    if (json.has("round")) {
      for (final JsonElement e : json.getAsJsonArray("round")) {
        final JsonObject r = e.getAsJsonObject();
        final int round = r.has("round") ? r.get("round").getAsInt() : 0;
        final JsonObject f = sub(r, "forti");
        if (f != null) {
          if (round == 4 || round == 5) {
            o.addProperty("novgorod_r" + round, num(f, "russi_novgorod"));
          }
          if (norway == 0 && ALLEATI.contains(s(f, "norvegia_di"))) {
            norway = round;
          }
          raids.addProperty("R" + round, num(f, "incursioni_germania"));
          if (round == 6 || round == 10) {
            o.addProperty("bombardieri_r" + round, num(f, "bombardieri_alleati"));
          }
        }
        final JsonObject nations = sub(r, "nazioni");
        final JsonObject de = nations == null ? null : sub(nations, "Germans");
        if (de != null) {
          repairs += num(de, "pu_riparazioni");
          if (round <= 14) {
            repairsTo14 += num(de, "pu_riparazioni");
          }
        }
      }
    }
    o.addProperty("norvegia_alleata_round", norway);
    o.add("incursioni", raids);
    o.addProperty("riparazioni_tedesche", repairs);
    o.addProperty("riparazioni_tedesche_r14", repairsTo14);
    int landing = 0;
    if (json.has("sbarchi")) {
      for (final JsonElement e : json.getAsJsonArray("sbarchi")) {
        final JsonObject l = e.getAsJsonObject();
        if ("Americans".equals(s(l, "nazione"))
            && num(l, "unita") >= SBARCO_MINIMO
            && (landing == 0 || num(l, "round") < landing)) {
          landing = (int) num(l, "round");
        }
      }
    }
    o.addProperty("primo_sbarco_usa_6", landing);
    // step RETE DI SBARCHI: US landings in the north, important targets taken and held
    int north = 0;
    int usa = 0;
    if (json.has("sbarchi")) {
      for (final JsonElement e : json.getAsJsonArray("sbarchi")) {
        final JsonObject l = e.getAsJsonObject();
        if ("Americans".equals(s(l, "nazione"))) {
          usa++;
          if (NORD.contains(s(l, "territorio"))) {
            north++;
          }
        }
      }
    }
    o.addProperty("sbarchi_usa", usa);
    o.addProperty("sbarchi_usa_nord", north);
    int important = 0;
    int held = 0;
    final Map<String, Double> rete = new LinkedHashMap<>();
    for (final JsonElement e : ConfrontoR3a.registro(json)) {
      final JsonObject d = e.getAsJsonObject();
      if (!"decisione".equals(s(d, "riga"))) {
        continue;
      }
      final JsonObject par = sub(d, "parametri");
      if ("SEGUITO_SBARCO".equals(s(d, "scelta"))
          && "Americans".equals(s(d, "nazione"))
          && par != null
          && par.has("importante")
          && par.get("importante").getAsBoolean()) {
        important++;
        if (par.has("ancora_alleato") && par.get("ancora_alleato").getAsBoolean()) {
          held++;
        }
      }
      if ("rete_sbarchi".equals(s(d, "tipo"))) {
        rete.merge(s(d, "scelta"), 1.0, Double::sum);
      }
    }
    o.addProperty("prese_importanti_usa", important);
    o.addProperty("prese_importanti_usa_tenute", held);
    // correction of 15/12: stable takes and takes of the stall apart, transports lost, the UK
    final JsonObject seg = new JsonObject();
    for (final JsonElement e : ConfrontoR3a.registro(json)) {
      final JsonObject d = e.getAsJsonObject();
      final JsonObject par = sub(d, "parametri");
      if (!"decisione".equals(s(d, "riga"))
          || !"SEGUITO_SBARCO".equals(s(d, "scelta"))
          || par == null) {
        continue;
      }
      final String nation = "British".equals(s(d, "nazione")) ? "uk" : "usa";
      final String kind =
          par.has("esito_rete")
              ? par.get("esito_rete").getAsString().toLowerCase(java.util.Locale.ROOT)
              : "senza_rete";
      final boolean still = par.has("ancora_alleato") && par.get("ancora_alleato").getAsBoolean();
      final String k = nation + "_" + kind;
      seg.addProperty(k, num(seg, k) + 1);
      if (still) {
        seg.addProperty(k + "_tenute", num(seg, k + "_tenute") + 1);
      }
      seg.addProperty(nation + "_sbarchi", num(seg, nation + "_sbarchi") + 1);
      seg.addProperty(
          nation + "_trasporti_persi",
          num(seg, nation + "_trasporti_persi") + num(par, "trasporti_persi"));
    }
    final JsonObject p6 = sub(json, "p6");
    seg.addProperty(
        "usa_trasporti_persi_totale", p6 == null ? 0 : num(p6, "usa_trasporti_persi_totale"));
    int ukLandings = 0;
    int ukNorth = 0;
    if (json.has("sbarchi")) {
      for (final JsonElement e : json.getAsJsonArray("sbarchi")) {
        final JsonObject l = e.getAsJsonObject();
        if ("British".equals(s(l, "nazione"))) {
          ukLandings++;
          if (NORD.contains(s(l, "territorio"))) {
            ukNorth++;
          }
        }
      }
    }
    seg.addProperty("uk_sbarchi_veri", ukLandings);
    seg.addProperty("uk_sbarchi_veri_nord", ukNorth);
    o.add("seguito", seg);
    final JsonObject rj = new JsonObject();
    rete.forEach(rj::addProperty);
    o.add("registro_rete", rj);
    final Map<String, Double> reg = new LinkedHashMap<>();
    for (final JsonElement e : ConfrontoR3a.registro(json)) {
      final JsonObject d = e.getAsJsonObject();
      if ("decisione".equals(s(d, "riga")) && s(d, "tipo").startsWith("forti_")) {
        reg.merge(s(d, "scelta"), 1.0, Double::sum);
      }
    }
    final JsonObject r = new JsonObject();
    reg.forEach(r::addProperty);
    o.add("registro", r);
    return o;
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
      final JsonObject b = sub(g.json(), "forti");
      if (b == null || !ConfrontoP12.valida(g.json())) {
        invalid.computeIfAbsent(code, k -> new int[1])[0]++;
        continue;
      }
      b.addProperty("vincitore", ConfrontoP12.vincitore(g.json()));
      b.addProperty("stallo", s(g.json(), "stato").startsWith("stallo"));
      final JsonObject esito = sub(g.json(), "esito");
      final int end =
          esito != null && esito.has("round_vittoria") && !esito.get("round_vittoria").isJsonNull()
              ? esito.get("round_vittoria").getAsInt()
              : (int) num(g.json(), "round_giocati");
      b.addProperty("round_fine", end);
      by.computeIfAbsent(code, k -> new ArrayList<>()).add(b);
    }
    if (by.isEmpty() && invalid.isEmpty()) {
      return;
    }
    md.append(
"""


### Alleati forti

""");
    md.append(
        "Tutte le nazioni \"Pro+ (Europe 1940)\"; Asse = Asse consigliato di P16b (G90R: impegno +"
            + " assedio + germania_veloce Q90 + guerra_russia_r3). F1 = casella \"Alleati forti\""
            + " (8 consigliati + bombardamento_germania + leningrado_fortezza), F0 = casella"
            + " \"Alleati consigliati\" (controllo), F2 = F0 + bombardamento_germania (senza fortezza)."
            + " Riferimento P16b G90R: "
            + RIF_VITTORIE
            + "/"
            + RIF_VALIDE
            + " vittorie Asse. Fisher esatto.\n\n");
    md.append(
        "| Config | Valide | Errori | Vittorie Asse | p contro F0 (R: contro F2 se giocata) | p contro P16b G90R | Mosca <="
            + " R10 / <= R14 | Berlino caduta (round medio) | Roma caduta (round medio) | Round"
            + " mediano a fine partita |\n");
    md.append("|---|---|---|---|---|---|---|---|---|---|\n");
    for (final String c : CONFIG) {
      final List<JsonObject> l = by.getOrDefault(c, List.of());
      if (l.isEmpty() && !invalid.containsKey(c)) {
        continue;
      }
      // step RETE DI SBARCHI: the R configurations against their base (F2 if played, else F0)
      final List<JsonObject> ref =
          by.getOrDefault(c.startsWith("R") && by.containsKey("F2") ? "F2" : "F0", List.of());
      final int wins = count(l, ConfrontoP14::axisWin);
      md.append("| ")
          .append(c)
          .append(" | ")
          .append(l.size())
          .append(" | ")
          .append(invalid.getOrDefault(c, new int[1])[0])
          .append(" | ")
          .append(frac(l, ConfrontoP14::axisWin))
          .append(" | ")
          .append(
              "F0".equals(c) || l.isEmpty() || ref.isEmpty()
                  ? "-"
                  : ConfrontoR5.pText(
                      ConfrontoR4.fisher(
                          wins, l.size(), count(ref, ConfrontoP14::axisWin), ref.size())))
          .append(" | ")
          .append(
              l.isEmpty()
                  ? "-"
                  : ConfrontoR5.pText(ConfrontoR4.fisher(wins, l.size(), RIF_VITTORIE, RIF_VALIDE)))
          .append(" | ")
          .append(frac(l, b -> ConfrontoP14.entro(b, "Mosca", 10)))
          .append(" / ")
          .append(frac(l, b -> ConfrontoP14.entro(b, "Mosca", 14)))
          .append(" | ")
          .append(caduta(l, "Berlino"))
          .append(" | ")
          .append(caduta(l, "Roma"))
          .append(" | ")
          .append(f(median(l, b -> num(b, "round_fine"))))
          .append(" |\n");
    }
    md.append(
        "\nObiettivi dello step (maggioranza delle partite): Norvegia alleata entro R5, primo"
            + " sbarco USA di almeno "
            + SBARCO_MINIMO
            + " unita' entro R6, russi a Novgorod a R4-R5 (obiettivo "
            + NOVGOROD_OBIETTIVO
            + "), 2-4 incursioni per round sulla Germania da R"
            + INCURSIONI_DAL
            + " (media R"
            + INCURSIONI_DAL
            + "-R"
            + INCURSIONI_AL
            + ", solo i round giocati).\n\n");
    md.append(
        "| Config | Norvegia alleata <= R5 | Sbarco USA >= 6 <= R6 | Russi Novgorod R4 / R5"
            + " (media) | Novgorod >= 30 a R4 o R5 | Incursioni/round R5-R10 (media) | Partite"
            + " con media >= 2 | Bombardieri alleati R6 / R10 | Riparazioni tedesche PU (<= R14 /"
            + " totale) |\n");
    md.append("|---|---|---|---|---|---|---|---|---|\n");
    for (final String c : CONFIG) {
      final List<JsonObject> l = by.getOrDefault(c, List.of());
      if (l.isEmpty()) {
        continue;
      }
      md.append("| ")
          .append(c)
          .append(" | ")
          .append(
              frac(
                  l,
                  b ->
                      num(b, "norvegia_alleata_round") > 0
                          && num(b, "norvegia_alleata_round") <= 5))
          .append(" | ")
          .append(
              frac(l, b -> num(b, "primo_sbarco_usa_6") > 0 && num(b, "primo_sbarco_usa_6") <= 6))
          .append(" | ")
          .append(f(mean(l, b -> num(b, "novgorod_r4"))))
          .append(" / ")
          .append(f(mean(l, b -> num(b, "novgorod_r5"))))
          .append(" | ")
          .append(
              frac(
                  l,
                  b ->
                      Math.max(num(b, "novgorod_r4"), num(b, "novgorod_r5")) >= NOVGOROD_OBIETTIVO))
          .append(" | ")
          .append(f(mean(l, ConfrontoForti::incursioniMedie)))
          .append(" | ")
          .append(frac(l, b -> incursioniMedie(b) >= 2))
          .append(" | ")
          .append(f(mean(l, b -> num(b, "bombardieri_r6"))))
          .append(" / ")
          .append(f(mean(l, b -> num(b, "bombardieri_r10"))))
          .append(" | ")
          .append(f(mean(l, b -> num(b, "riparazioni_tedesche_r14"))))
          .append(" / ")
          .append(f(mean(l, b -> num(b, "riparazioni_tedesche"))))
          .append(" |\n");
    }
    md.append(
        "\nRete di sbarchi (R25/R33/R50 = base + rete_sbarchi con soglia di tenuta 25/33/50%):"
            + " sbarchi veri USA a partita, di cui al nord ("
            + String.join(", ", new java.util.TreeSet<>(NORD))
            + "); prese USA di bersagli importanti (fabbrica, capitale, citta' della vittoria) da"
            + " sbarco_concentrato e quante ancora alleate dopo il turno dell'Asse.\n\n");
    md.append(
        "| Config | Sbarchi USA (media) | Al nord (media) | Partite con sbarco al nord | Prese"
            + " importanti USA (totale) | Tenute un round dopo | Registro rete (totale) |\n");
    md.append("|---|---|---|---|---|---|---|\n");
    for (final String c : CONFIG) {
      final List<JsonObject> l = by.getOrDefault(c, List.of());
      if (l.isEmpty()) {
        continue;
      }
      final Map<String, Double> rr = new TreeMap<>();
      for (final JsonObject b : l) {
        final JsonObject r = sub(b, "registro_rete");
        if (r != null) {
          r.entrySet().forEach(e -> rr.merge(e.getKey(), e.getValue().getAsDouble(), Double::sum));
        }
      }
      final List<String> parts = new ArrayList<>();
      rr.forEach((k, v) -> parts.add(k + " " + Math.round(v)));
      final double imp = l.stream().mapToDouble(b -> num(b, "prese_importanti_usa")).sum();
      final double held = l.stream().mapToDouble(b -> num(b, "prese_importanti_usa_tenute")).sum();
      md.append("| ")
          .append(c)
          .append(" | ")
          .append(f(mean(l, b -> num(b, "sbarchi_usa"))))
          .append(" | ")
          .append(f(mean(l, b -> num(b, "sbarchi_usa_nord"))))
          .append(" | ")
          .append(frac(l, b -> num(b, "sbarchi_usa_nord") > 0))
          .append(" | ")
          .append(Math.round(imp))
          .append(" | ")
          .append(Math.round(held))
          .append(imp > 0 ? " (" + Math.round(100 * held / imp) + "%)" : "")
          .append(" | ")
          .append(parts.isEmpty() ? "-" : String.join(", ", parts))
          .append(" |\n");
    }
    // correction of 15/12: the takes by kind, the transports, the UK
    md.append(
"""

Rete di sbarchi, correzioni del 15/12 (zona di scarico meno minacciata, niente sbarco con trasporti esposti oltre la soglia, scorta piena, Regno Unito che costruisce nodi): sbarchi di sbarco_concentrato seguiti un round dopo, per esito della regola (presa stabile, presa per stallo, nodo; senza rete = configurazione base), quanti ancora alleati dopo il turno dell'Asse; trasporti persi nel turno nemico dopo lo sbarco e trasporti USA persi in tutta la partita (media a partita).

""");
    md.append(
        "| Config | Nazione | Sbarchi seguiti | Prese stabili (tenute) | Prese per stallo (tenute) |"
            + " Nodi (tenuti) | Senza rete (tenuti) | Trasporti persi dopo lo sbarco (media) |"
            + " Trasporti USA persi in partita (media) | Sbarchi veri (media) / al nord |\n");
    md.append("|---|---|---|---|---|---|---|---|---|---|\n");
    for (final String c : CONFIG) {
      final List<JsonObject> l = by.getOrDefault(c, List.of());
      if (l.isEmpty()) {
        continue;
      }
      for (final String n : List.of("usa", "uk")) {
        final ToDoubleFunction<String> sum =
            k ->
                l.stream()
                    .mapToDouble(
                        b -> {
                          final JsonObject x = sub(b, "seguito");
                          return x == null ? 0 : num(x, k);
                        })
                    .sum();
        final java.util.function.Function<String, String> kind =
            k -> {
              final long a = Math.round(sum.applyAsDouble(n + "_" + k));
              final long h = Math.round(sum.applyAsDouble(n + "_" + k + "_tenute"));
              return a == 0 ? "0" : a + " (" + h + ", " + Math.round(100.0 * h / a) + "%)";
            };
        md.append("| ")
            .append(c)
            .append(" | ")
            .append("usa".equals(n) ? "USA" : "Regno Unito")
            .append(" | ")
            .append(Math.round(sum.applyAsDouble(n + "_sbarchi")))
            .append(" | ")
            .append(kind.apply("presa_stabile"))
            .append(" | ")
            .append(kind.apply("presa_stallo"))
            .append(" | ")
            .append(kind.apply("nodo"))
            .append(" | ")
            .append(kind.apply("senza_rete"))
            .append(" | ")
            .append(f(sum.applyAsDouble(n + "_trasporti_persi") / l.size()))
            .append(" | ")
            .append(
                "usa".equals(n)
                    ? f(sum.applyAsDouble("usa_trasporti_persi_totale") / l.size())
                    : "-")
            .append(" | ")
            .append(
                "usa".equals(n)
                    ? f(mean(l, b -> num(b, "sbarchi_usa")))
                        + " / "
                        + f(mean(l, b -> num(b, "sbarchi_usa_nord")))
                    : f(sum.applyAsDouble("uk_sbarchi_veri") / l.size())
                        + " / "
                        + f(sum.applyAsDouble("uk_sbarchi_veri_nord") / l.size()))
            .append(" |\n");
      }
    }
    // the register of the two rules, F1
    final Map<String, Double> reg = new TreeMap<>();
    for (final JsonObject b : by.getOrDefault("F1", List.of())) {
      final JsonObject r = sub(b, "registro");
      if (r != null) {
        r.entrySet().forEach(e -> reg.merge(e.getKey(), e.getValue().getAsDouble(), Double::sum));
      }
    }
    if (!reg.isEmpty()) {
      md.append("\nRegistro delle due regole (F1, righe totali): ");
      final List<String> parts = new ArrayList<>();
      reg.forEach((k, v) -> parts.add(k + " " + Math.round(v)));
      md.append(String.join(", ", parts)).append(".\n");
    }
  }

  /** Mean raids per round from round 5 to 10 among the rounds played (0 if none). */
  static double incursioniMedie(final JsonObject b) {
    final JsonObject r = sub(b, "incursioni");
    double sum = 0;
    int n = 0;
    for (int round = INCURSIONI_DAL; round <= INCURSIONI_AL; round++) {
      if (r != null && r.has("R" + round)) {
        sum += r.get("R" + round).getAsDouble();
        n++;
      }
    }
    return n == 0 ? 0 : sum / n;
  }

  private static String caduta(final List<JsonObject> l, final String city) {
    final List<Double> rounds = new ArrayList<>();
    for (final JsonObject b : l) {
      final JsonObject k = sub(b, "cadute");
      if (k != null && k.has(city) && k.get(city).getAsInt() > 0) {
        rounds.add(k.get(city).getAsDouble());
      }
    }
    return rounds.size()
        + "/"
        + l.size()
        + " ("
        + f(rounds.stream().mapToDouble(d -> d).average().orElse(Double.NaN))
        + ")";
  }

  private static int count(final List<JsonObject> l, final Predicate<JsonObject> p) {
    return (int) l.stream().filter(p).count();
  }

  private static String frac(final List<JsonObject> l, final Predicate<JsonObject> p) {
    if (l.isEmpty()) {
      return "-";
    }
    final int k = count(l, p);
    return k + "/" + l.size() + " (" + Math.round(100.0 * k / l.size()) + "%)";
  }

  private static double mean(final List<JsonObject> l, final ToDoubleFunction<JsonObject> v) {
    return l.stream().mapToDouble(v).average().orElse(Double.NaN);
  }

  private static double median(final List<JsonObject> l, final ToDoubleFunction<JsonObject> v) {
    final double[] a = l.stream().mapToDouble(v).sorted().toArray();
    if (a.length == 0) {
      return Double.NaN;
    }
    return a.length % 2 == 1 ? a[a.length / 2] : (a[a.length / 2 - 1] + a[a.length / 2]) / 2;
  }

  @Nullable
  private static JsonObject sub(@Nullable final JsonObject j, final String key) {
    return j != null && j.has(key) && j.get(key).isJsonObject() ? j.getAsJsonObject(key) : null;
  }

  private static double num(@Nullable final JsonObject o, final String k) {
    return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsDouble() : 0;
  }

  private static String s(@Nullable final JsonObject o, final String k) {
    return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
  }

  private static String f(final double v) {
    return Double.isNaN(v) ? "-" : String.format(Locale.ROOT, "%.1f", v).replace('.', ',');
  }
}
