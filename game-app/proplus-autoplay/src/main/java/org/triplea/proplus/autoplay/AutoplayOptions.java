package org.triplea.proplus.autoplay;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import javax.annotation.Nullable;

/**
 * Parameters of one autoplay game, from the command line.
 *
 * <pre>
 * --mappa PATH         map XML (required), eg. ww2eur40_2nd_edition.xml
 * --round N            last round played (default 12)
 * --piano A=X,...      plan per alliance, eg. Axis=A,Allies=1 (default: "auto" = Automatico)
 * --rischio A=L,...    base risk level per alliance, 1-5 or name (default Equilibrato)
 * --tipo A=T,...       player type per alliance: proplus | hard | stratega (default proplus;
 *                       stratega = "Pro+ Stratega LLM", cap of the game = --budget-operazioni)
 * --decisore A=D,...   Pro+ decider per alliance: regole | file:PATH | llm (default regole; PATH =
 *                      directives file or folder, see DecisoreFile; llm = LLM strategist through
 *                      the API key, Claude Haiku with ANTHROPIC_API_KEY of the environment;
 *                      llm:MODEL = another model of the provider, eg llm:claude-sonnet-5-5)
 * --ablazione A=C+C,.. Pro+ components turned off per alliance (step ABLAZIONE): ids of
 *                      games.strategy.triplea.ai.proplus.Ablazione joined by "+", or "nudo" (all)
 * --operazione A=ID,.. joint operation turned on per alliance (step PROVA DI VALORE): id of
 *                      games.strategy.triplea.ai.proplus.OperazioneCongiunta (egitto, francia)
 * --operazione-decisore A=llm[:MODEL],..  who decides the operation's decision points (step
 *                      PROVALLM): absent = the v2 formula; llm = Claude Sonnet 5.5 with
 *                      ANTHROPIC_API_KEY (llm:MODEL another model)
 * --budget-operazioni USD  hard cap in USD of the LLM calls of the operations in this game
 *                      (default 1.0); over it the formula decides
 * --tetto-strategia P  step C2: cap (percent) of the PUs the "Pro+ Stratega LLM" gives to the
 *                      strategy after its computed defense (default: the data file, 70)
 * --stratega-spento A=S+S,..  step R0: switches of the "Pro+ Stratega LLM" turned off per
 *                      alliance (liste, tenute, ombra; see StrategaInterruttori)
 * --stratega-acceso A=S+S,..  step R2a: switches turned on (eg tenute, off by default)
 *                      (step P14: also for europa1940, on top of the boxes: aerei_corretti)
 * --quota-operazione A=P,..  step R6 (D): share (percent) of the PUs of the commitment's
 *                      operation per alliance (default: the data file, 70)
 * --stratega-regole S  step R1: "si" = the strategist answers with the rule-based baseline
 *                      (StrategaRegole, no network, cost 0) instead of the LLM
 * --mappa FILE         the map XML, or a saved game (.tsvg) that goes on from where it was
 * --seme N             seed of the game dice (default 1; the AI's own simulations stay random)
 * --output DIR         output folder (default autoplay-output)
 * --minuti N           wall-clock limit; the game stops and the summary is partial (default 55)
 * --nome TEXT          name of the game in the summaries (default: from the other parameters)
 * --fino-a-vittoria S  step PARTITA COMPLETA: "si" = the game goes on until an alliance wins by the
 *                      map's victory triggers (held for a complete round, see Vittoria); --round
 *                      and --minuti are then the safety caps and a game that reaches one without a
 *                      winner is a "stallo" (default no: the behaviour of the other modes)
 * --profilo-caselle A=si|no,..  step PF1: the two boxes of the panel written in a user profile
 *                      of the game's own (output/profilo) through the panel's code: Allies =
 *                      "Alleati consigliati", Axis = "Asse consigliato"; read by the player type
 *                      europa1940 ("Pro+ (Europe 1940)"); Allies=forti (step ALLEATI FORTI) also
 *                      ticks the box "Alleati forti" (Alleati consigliati + the two new rules)
 * --quota-veloce A=P,..  step P16: the share Q (percent) of the land purchase in fast units of
 *                      the switch germania_veloce per alliance (default: the data file, 70)
 * --rete-tenuta A=P,..  step RETE DI SBARCHI: the hold threshold (percent, Axis retakes at most P)
 *                      of the switch rete_sbarchi per alliance (default: the data file, 33)
 * </pre>
 *
 * <p>Player type {@code europa1940} (step PF1) = "Pro+ (Europe 1940)", the one of new games.
 */
record AutoplayOptions(
    Path mappa,
    int round,
    Map<String, String> piani,
    Map<String, String> rischi,
    Map<String, String> tipi,
    Map<String, String> decisori,
    Map<String, String> ablazioni,
    Map<String, String> operazioni,
    Map<String, String> decisoriOperazione,
    double budgetOperazioni,
    @Nullable Double tettoStrategia,
    Map<String, String> strategaSpenti,
    Map<String, String> strategaAccesi,
    Map<String, Double> quoteOperazione,
    boolean strategaRegole,
    long seme,
    Path output,
    int minuti,
    @Nullable String nome,
    boolean finoAVittoria,
    Map<String, String> profiloCaselle,
    Map<String, Double> quoteVeloci,
    Map<String, Double> reteTenute) {

  static final String PROPLUS = "proplus";
  static final String HARD = "hard";
  static final String STRATEGA = "stratega";
  static final String EUROPA1940 = "europa1940";
  static final String LLM = "llm";

  static AutoplayOptions parse(final String[] args) {
    final Map<String, String> values = new LinkedHashMap<>();
    for (int i = 0; i < args.length; i++) {
      final String key = args[i];
      if (!key.startsWith("--") || i + 1 >= args.length) {
        throw new IllegalArgumentException("Parametro non valido: " + key);
      }
      values.put(key.substring(2), args[++i]);
    }
    final String map = values.get("mappa");
    if (map == null) {
      throw new IllegalArgumentException("Manca --mappa <file XML della mappa>");
    }
    final Map<String, String> types = pairs(values.get("tipo"));
    types.replaceAll((alliance, type) -> type(type));
    return new AutoplayOptions(
        Path.of(map),
        Integer.parseInt(values.getOrDefault("round", "12")),
        pairs(values.get("piano")),
        pairs(values.get("rischio")),
        types,
        deciders(values.get("decisore")),
        ablations(values.get("ablazione")),
        operations(values.get("operazione")),
        operationDeciders(values.get("operazione-decisore")),
        Double.parseDouble(
            values.getOrDefault(
                "budget-operazioni",
                String.valueOf(
                    games.strategy.triplea.ai.proplus.DecisoreOperazione.BUDGET_DEFAULT))),
        cap(values.get("tetto-strategia")),
        strategistSwitches(values.get("stratega-spento")),
        strategistSwitches(values.get("stratega-acceso")),
        shares(values.get("quota-operazione")),
        "si".equalsIgnoreCase(values.getOrDefault("stratega-regole", "no")),
        Long.parseLong(values.getOrDefault("seme", "1")),
        Path.of(values.getOrDefault("output", "autoplay-output")),
        Integer.parseInt(values.getOrDefault("minuti", "55")),
        values.get("nome"),
        "si".equalsIgnoreCase(values.getOrDefault("fino-a-vittoria", "no")),
        pairs(values.get("profilo-caselle")),
        shares(values.get("quota-veloce")),
        shares(values.get("rete-tenuta")));
  }

  /** "Axis=liste+tenute": every id must be a switch of the strategist (step R0). */
  static Map<String, String> strategistSwitches(@Nullable final String text) {
    final Map<String, String> map = pairs(text);
    map.replaceAll(
        (alliance, s) -> {
          final java.util.List<String> ids = new java.util.ArrayList<>();
          for (final String id : s.split("\\+")) {
            ids.add(
                games.strategy.triplea.ai.proplus.StrategaInterruttori.of(id)
                    .orElseThrow(
                        () ->
                            new IllegalArgumentException(
                                "Interruttore dello Stratega non valido per "
                                    + alliance
                                    + ": "
                                    + id
                                    + " (liste, tenute, ombra)"))
                    .id());
          }
          return String.join(",", ids);
        });
    return map;
  }

  /** Switches of the strategist turned on for {@code alliance}, comma separated ("" = none). */
  String strategaAcceso(final String alliance) {
    return strategaAccesi.getOrDefault(alliance, "");
  }

  /** Switches of the strategist turned off for {@code alliance}, comma separated ("" = none). */
  String strategaSpento(final String alliance) {
    return strategaSpenti.getOrDefault(alliance, "");
  }

  /** Step R6 (D): "Axis=80": the operation's share per alliance, each 0-100. */
  static Map<String, Double> shares(@Nullable final String text) {
    final Map<String, Double> out = new LinkedHashMap<>();
    pairs(text).forEach((alliance, v) -> out.put(alliance, cap(v)));
    return out;
  }

  /** Step R6 (D): the operation's share of {@code alliance}, null = the data file's. */
  @Nullable
  Double quotaOperazione(final String alliance) {
    return quoteOperazione.get(alliance);
  }

  /** Step P16: the share of fast units of {@code alliance}, null = the data file's. */
  @Nullable
  Double quotaVeloce(final String alliance) {
    return quoteVeloci.get(alliance);
  }

  /** Step RETE DI SBARCHI: the hold threshold of {@code alliance}, null = the data file's. */
  @Nullable
  Double reteTenuta(final String alliance) {
    return reteTenute.get(alliance);
  }

  /** "--tetto-strategia 70": a percent 0-100, or null (the data file's value). */
  static @Nullable Double cap(@Nullable final String text) {
    if (text == null) {
      return null;
    }
    final double v = Double.parseDouble(text.trim());
    if (v < 0 || v > 100) {
      throw new IllegalArgumentException("Tetto della strategia non valido: " + text + " (0-100)");
    }
    return v;
  }

  /** Player type of {@code alliance}: {@link #PROPLUS} unless set to {@link #HARD}. */
  String tipo(final String alliance) {
    return tipi.getOrDefault(alliance, PROPLUS);
  }

  Optional<String> piano(final String alliance) {
    return Optional.ofNullable(piani.get(alliance));
  }

  Optional<String> rischio(final String alliance) {
    return Optional.ofNullable(rischi.get(alliance));
  }

  /** {@code regole}, {@code file:PATH} or {@code llm} of {@code alliance} (default regole). */
  String decisore(final String alliance) {
    return decisori.getOrDefault(alliance, "regole");
  }

  /**
   * Components turned off for {@code alliance}, comma separated as in the game property (empty =
   * none).
   */
  String ablazione(final String alliance) {
    return ablazioni.getOrDefault(alliance, "");
  }

  /** Joint operation of {@code alliance} ("" = none). */
  String operazione(final String alliance) {
    return operazioni.getOrDefault(alliance, "");
  }

  /** Who decides the joint operation of {@code alliance}: "" = the formula, "llm[:MODEL]". */
  String decisoreOperazione(final String alliance) {
    return decisoriOperazione.getOrDefault(alliance, "");
  }

  /** "Axis=llm,Allies=llm:claude-sonnet-5-5". */
  static Map<String, String> operationDeciders(@Nullable final String text) {
    final Map<String, String> map = pairs(text);
    map.forEach(
        (alliance, d) -> {
          if (!d.equals(LLM) && !(d.startsWith(LLM + ":") && d.length() > LLM.length() + 1)) {
            throw new IllegalArgumentException(
                "Decisore delle operazioni non valido per "
                    + alliance
                    + ": "
                    + d
                    + " (llm | llm:MODELLO)");
          }
        });
    return map;
  }

  /** "Axis=egitto,Allies=francia": every id must be an operation of that alliance. */
  static Map<String, String> operations(@Nullable final String text) {
    final Map<String, String> map = pairs(text);
    map.forEach(
        (alliance, id) -> {
          final var def = games.strategy.triplea.ai.proplus.OperazioneCongiunta.definizione(id);
          if (def.isEmpty() || !def.get().alleanza().equals(alliance)) {
            throw new IllegalArgumentException(
                "Operazione non valida per "
                    + alliance
                    + ": "
                    + id
                    + " (note: "
                    + games.strategy.triplea.ai.proplus.OperazioneCongiunta.ids()
                    + ")");
          }
        });
    return map;
  }

  /** "Axis=rallentamento+rischio_fronte,Allies=nudo": every id must be a known component. */
  static Map<String, String> ablations(@Nullable final String text) {
    final Map<String, String> map = pairs(text);
    map.replaceAll(
        (alliance, a) -> {
          final String list = a.replace('+', ',');
          try {
            games.strategy.triplea.ai.proplus.Ablazione.parse(list);
          } catch (final IllegalArgumentException e) {
            throw new IllegalArgumentException(
                "Ablazione non valida per " + alliance + ": " + e.getMessage(), e);
          }
          return list;
        });
    return map;
  }

  /** "Allies=file:/x/y,Axis=regole": each value is "regole" or "file:PATH". */
  static Map<String, String> deciders(@Nullable final String text) {
    final Map<String, String> map = pairs(text);
    map.forEach(
        (alliance, d) -> {
          if (!d.equals("regole")
              && !d.equals(LLM)
              && !(d.startsWith(LLM + ":") && d.length() > LLM.length() + 1)
              && !(d.startsWith("file:") && d.length() > "file:".length())) {
            throw new IllegalArgumentException(
                "Decisore non valido per "
                    + alliance
                    + ": "
                    + d
                    + " (regole | file:PERCORSO | llm | llm:MODELLO)");
          }
        });
    return map;
  }

  /** "Axis=A,Allies=1" -> {Axis: A, Allies: 1}. */
  static Map<String, String> pairs(@Nullable final String text) {
    final Map<String, String> map = new LinkedHashMap<>();
    if (text == null || text.isBlank()) {
      return map;
    }
    for (final String item : text.split(",")) {
      final String[] kv = item.split("=", 2);
      if (kv.length != 2 || kv[0].isBlank() || kv[1].isBlank()) {
        throw new IllegalArgumentException("Atteso ALLEANZA=VALORE, trovato: " + item);
      }
      map.put(kv[0].trim(), kv[1].trim());
    }
    return map;
  }

  private static String type(final String text) {
    final String t = text.toLowerCase(Locale.ROOT).replace("+", "plus").replace("-", "");
    return switch (t) {
      case PROPLUS, "pro", "plus" -> PROPLUS;
      case HARD -> HARD;
      case STRATEGA, "strategallm", "llm" -> STRATEGA;
      case EUROPA1940, "plus1940", "pf1" -> EUROPA1940;
      default -> throw new IllegalArgumentException("Tipo di giocatore non valido: " + text);
    };
  }
}
