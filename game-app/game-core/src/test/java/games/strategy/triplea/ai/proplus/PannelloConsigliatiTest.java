package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.properties.GameProperties;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.triplea.ai.proplus.strategia.Decisori;
import games.strategy.triplea.ai.proplus.strategia.llm.Fornitore;
import games.strategy.triplea.ai.proplus.strategia.llm.Modalita;
import games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega;
import games.strategy.triplea.ai.proplus.strategia.llm.Risposta;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.triplea.io.IoUtils;

/**
 * Steps P11, P12, PF1: the two boxes of the panel ("Alleati consigliati", "Asse consigliato"), on
 * by default; "Pro+ (Europe 1940)" plays exactly the autoplay configurations of P12/P13 (player
 * type "stratega" without a key) with the switches of the boxes; the old player type "Pro+ Stratega
 * LLM" keeps reading the profile's switches (no profile = nothing on, as in the autoplay).
 */
class PannelloConsigliatiTest extends AbstractClientSettingTestCase {
  private static final List<String> NATIONS =
      List.of("Americans", "British", "Russians", "Germans", "Italians");
  private static final Set<String> AXIS =
      Set.of(
          "impegno",
          "assedio",
          "germania_veloce",
          "guerra_russia_r3",
          // 16/12: step DIFESA AEREA (Axis wins 78 vs 43 on 100 games each)
          "riparazioni_misurate",
          "caccia_intercettori",
          "niente_neutrali");
  private static final Set<String> EIGHT =
      Set.of(
          "usa_proporzione",
          "sbarco_concentrato",
          "niente_neutrali",
          "norvegia_presto",
          "norvegia_esposta",
          "ponte_concentrato",
          "taranto",
          "ponte_alleato",
          // 14/12: the ninth, confirmed on 300 games (step ALLEATI FORTI)
          "bombardamento_germania",
          // 16/12: the tenth, Matteo's choice after the R50 runs (step RETE DI SBARCHI)
          "rete_sbarchi",
          // 16/12: step DIFESA AEREA (no measurable effect for the Allies, not worse)
          "riparazioni_misurate",
          "caccia_intercettori",
          // 19/12: step SBARCHI ESPOSTI (Moscow by R8 29% vs 42%, wins unchanged)
          "sbarchi_esposti",
          // 20/12: step PRESIDIO ALLEATO (Egypt held more, wins unchanged)
          "presidio_alleato",
          // 22/12: step SPOLA (idle US transports -40%, Rome falls 31% -> 60%, wins unchanged)
          "spola",
          // 23/12: step SCRAMBLE (a computing error corrected, no measured effect)
          "scramble_difesa",
          // 24/12: step FORZA STABILE USA (US transports lost 10.8 -> 2.8, landed units +19)
          "forza_stabile_usa",
          // 24/12, Matteo: the port no longer blocked (30 games of 180 -> 1 of 90); infantry +
          // tanks
          "porto_sicuro_usa",
          "fanteria_carri_usa",
          // 24/12, Matteo: each ship in the turn it is back (no measured effect, exact count)
          "trasporti_ritorno_usa",
          // 26/12, Matteo: the US and British landing (step SBARCO USA E UK)
          "quota_ovest_uk",
          "sbarco_comune",
          "tieni_testa",
          "avanzata_massa",
          "sbarco_presto",
          "sbarco_insieme_r5",
          "scorta_minaccia_usa",
          // 27/12, Matteo: the troops without a new target reinforce a bridgehead that holds
          "rinforza_teste",
          // 28/12, Matteo: the free fighters escort the raids
          "scorta_bombardieri",
          // 28/12, Matteo: the British transports built overseas sail with the US fleet
          "trasporti_al_sicuro",
          // 29/12, Matteo: Hard's transports leave the garrisons; no advance into a sure retake
          "guarnigioni_ferme",
          "avanzata_prudente",
          // 29/12, Matteo: the advance leaves a guard; the free warships cover the British
          // transports
          "partenza_difesa",
          "scorta_scarico",
          "attacchi_concentrati",
          // 1/1, Matteo: transports only for the troops that exist (200 games)
          "navi_per_truppe",
          // 1/1, Matteo: escort capped by what is at sea (400 games), guard ships counted (200)
          "scorta_proporzionata",
          "spola_navi_comprate");

  private @TempDir Path profile;

  @BeforeEach
  void setUp() {
    System.setProperty(ProfiloStratega.FOLDER_PROPERTY, profile.toString());
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(ProfiloStratega.FOLDER_PROPERTY);
    DecisoreOperazione.setFabbrica(null);
  }

  // ---------------------------------------------------------------------------- the boxes

  @Test
  void withoutAProfileBothBoxesAreOn() {
    final ProfiloStratega p = ProfiloStratega.carica();

    assertThat(p.alleatiConsigliati()).isTrue();
    assertThat(p.asseConsigliato()).isTrue();
  }

  @Test
  void theBoxesTurnedOffAreSavedAndReadBack() throws IOException {
    final ProfiloStratega p = ProfiloStratega.carica();
    p.setAlleatiConsigliati(false);
    p.setAsseConsigliato(false);
    p.salva();

    final ProfiloStratega again = ProfiloStratega.carica();
    assertThat(again.alleatiConsigliati()).isFalse();
    assertThat(again.asseConsigliato()).isFalse();
    again.normalizza(); // as the panel does when opened
    assertThat(again.alleatiConsigliati()).isFalse();
    assertThat(again.asseConsigliato()).isFalse();
  }

  @Test
  void theBoxesTurnedOnAreSavedAndReadBack() throws IOException {
    final ProfiloStratega p = ProfiloStratega.carica();
    p.setAlleatiConsigliati(true);
    p.setAsseConsigliato(false);
    p.salva();

    final ProfiloStratega again = ProfiloStratega.carica();
    assertThat(again.alleatiConsigliati()).isTrue();
    assertThat(again.asseConsigliato()).isFalse();
  }

  @Test
  void anOldProfileLoadsWithBothBoxesOnAndKeepsTheKey() throws IOException {
    oldProfile(
        """
        pannello=p12
        chiave.anthropic=sk-ant-finta-1234
        usa_proporzione=no
        ponte_uk=si
        compiti=si
        assedio=no
        italia_convoglio=si
        """);

    final ProfiloStratega p = ProfiloStratega.carica();

    assertThat(p.alleatiConsigliati()).isTrue();
    assertThat(p.asseConsigliato()).isTrue();
    assertThat(p.taranto()).isTrue();
    assertThat(p.ponteUk()).isFalse();
    assertThat(p.compiti()).isFalse();
    assertThat(p.italiaConvoglio()).isFalse();
    assertThat(p.chiaveSalvata(Fornitore.ANTHROPIC)).contains("sk-ant-finta-1234");
  }

  @Test
  void aProfileWithoutMarkerLoadsWithBothBoxesOn() throws IOException {
    oldProfile("impegno=si\n");

    final ProfiloStratega p = ProfiloStratega.carica();

    assertThat(p.alleatiConsigliati()).isTrue();
    assertThat(p.asseConsigliato()).isTrue();
    assertThat(p.impegno()).isFalse();
  }

  @Test
  void aProfileSavedFromNowOnKeepsItsSwitchesForTheAutoplayAndTheTests() throws IOException {
    final ProfiloStratega p = ProfiloStratega.carica();
    p.setPonteUk(true);
    p.salva();

    assertThat(ProfiloStratega.carica().ponteUk()).isTrue();
  }

  // ------------------------------------------------------------------ "Pro+ (Europe 1940)"

  @Test
  void europa1940WithoutAProfilePlaysTheEightAlliesAndImpegnoAssedio() {
    final GameData data = registeredEuropa1940();
    final GameProperties props = data.getProperties();

    assertThat(Set.copyOf(StrategaInterruttori.accesi(props, "Allies"))).isEqualTo(EIGHT);
    assertThat(Set.copyOf(StrategaInterruttori.accesi(props, "Axis"))).isEqualTo(AXIS);
    for (final String alliance : List.of("Allies", "Axis")) {
      assertThat(Ablazione.spenti(props, alliance))
          .isEqualTo(EnumSet.allOf(Ablazione.Componente.class));
      assertThat(Stratega.senzaLlm(props, alliance)).isTrue();
      assertThat(Decisori.getModalita(props, alliance)).isEqualTo(Modalita.REGOLE);
    }
    assertThat(Stratega.nazioni(props, "Allies"))
        .containsExactlyInAnyOrder("Americans", "British", "Russians");
  }

  @Test
  void europa1940WithBothBoxesOffIsHard() throws IOException {
    final ProfiloStratega p = ProfiloStratega.carica();
    p.setAlleatiConsigliati(false);
    p.setAsseConsigliato(false);
    p.salva();

    final GameProperties props = registeredEuropa1940().getProperties();

    assertThat(StrategaInterruttori.accesi(props, "Allies")).isEmpty();
    assertThat(StrategaInterruttori.accesi(props, "Axis")).isEmpty();
    assertThat(Ablazione.spenti(props, "Allies"))
        .isEqualTo(EnumSet.allOf(Ablazione.Componente.class));
  }

  @Test
  void europa1940IgnoresTheOtherSwitchesOfTheProfile() throws IOException {
    final ProfiloStratega p = ProfiloStratega.carica();
    p.setAlleatiConsigliati(false);
    p.setAsseConsigliato(true);
    p.setPonteUk(true);
    p.setCompiti(true);
    p.setItaliaConvoglio(true);
    p.salva();

    final GameProperties props = registeredEuropa1940().getProperties();

    assertThat(StrategaInterruttori.accesi(props, "Allies")).isEmpty();
    assertThat(Set.copyOf(StrategaInterruttori.accesi(props, "Axis"))).isEqualTo(AXIS);
  }

  /**
   * The autoplay configurations "Alleati finali + taranto" (P13 r1 and combinations 1xx) and
   * "assedio" (Axis=impegno+assedio): player type "stratega" ({@link ProPlusStrategaAi}), no
   * profile, the switches written by {@code AutoplayRunner.configure} (stratega-spento "",
   * stratega-acceso), the rules as strategic decider. "Pro+ (Europe 1940)" with both boxes on
   * reaches the same state of every switch, ablation and decider.
   */
  @Test
  void europa1940EqualsTheAutoplayConfigurations() {
    final GameData autoplay = TestMapGameData.GLOBAL1940.getGameData();
    final GameProperties a = autoplay.getProperties();
    for (final String alliance : List.of("Allies", "Axis")) {
      Decisori.set(a, alliance, games.strategy.triplea.ai.proplus.strategia.Decisore.REGOLE, "");
      Ablazione.set(a, alliance, "");
      DecisoreOperazione.set(a, alliance, "");
      StrategaInterruttori.set(a, alliance, "");
    }
    StrategaInterruttori.accendi(a, "Allies", String.join(",", EIGHT));
    StrategaInterruttori.accendi(a, "Axis", String.join(",", AXIS));
    LeveP16.setQuota(a, "Axis", 90.0);
    for (final String n : NATIONS) {
      Stratega.registra(autoplay, autoplay.getPlayerList().getPlayerId(n));
    }
    final GameProperties e = registeredEuropa1940().getProperties();

    for (final String alliance : List.of("Allies", "Axis")) {
      for (final StrategaInterruttori s : StrategaInterruttori.values()) {
        assertThat(s.acceso(e, alliance))
            .as(alliance + " " + s.id())
            .isEqualTo(s.acceso(a, alliance));
      }
      assertThat(Ablazione.spenti(e, alliance)).isEqualTo(Ablazione.spenti(a, alliance));
      assertThat(DecisoreOperazione.modello(e, alliance))
          .isEqualTo(DecisoreOperazione.modello(a, alliance));
      assertThat(Decisori.getModalita(e, alliance)).isEqualTo(Decisori.getModalita(a, alliance));
      assertThat(Stratega.nazioni(e, alliance)).isEqualTo(Stratega.nazioni(a, alliance));
      assertThat(LeveP16.quota(e, alliance)).isEqualTo(LeveP16.quota(a, alliance));
    }
  }

  @Test
  void europa1940NeverReachesTheLlmEvenWithAWorkingTransport() {
    final boolean[] called = {false};
    DecisoreOperazione.setFabbrica(
        model ->
            new DecisoreOperazione.Trasporto() {
              @Override
              public Optional<String> nonDisponibile() {
                return Optional.empty();
              }

              @Override
              public Risposta chiama(
                  final games.strategy.triplea.ai.proplus.strategia.llm.Richiesta r) {
                called[0] = true;
                throw new IllegalStateException("no call expected");
              }
            });
    final GameProperties props = registeredEuropa1940().getProperties();

    final DecisoreOperazione.Trasporto t =
        DecisoreOperazione.trasporto(props, "Allies", "claude-test");

    assertThat(t.nonDisponibile()).contains(Stratega.MOTIVO_SENZA_LLM);
    assertThat(called[0]).isFalse();
  }

  @Test
  void theTurnTraceHasTheSwitchesOnAndThePlayerTypes() {
    final GameData data = registeredEuropa1940();
    final games.strategy.engine.data.GamePlayer british =
        data.getPlayerList().getPlayerId("British");
    british.setWhoAmI("AI:" + ProPlusEuropa1940Ai.PLAYER_LABEL);

    Tracciamento1940.inizioTurno(data, british);

    final com.google.gson.JsonObject o =
        Tracciamento1940.letto(data.getProperties(), "Allies").orElseThrow();
    final Set<String> on = new java.util.HashSet<>();
    o.getAsJsonArray("interruttori_attivi").forEach(e -> on.add(e.getAsString()));
    assertThat(on).containsAll(EIGHT);
    assertThat(o.getAsJsonObject("tipi_giocatore").get("British").getAsString())
        .isEqualTo(ProPlusEuropa1940Ai.PLAYER_LABEL);
    assertThat(o.get("senza_llm").getAsBoolean()).isTrue();
    assertThat(RegistroDecisioni.righe(data))
        .anyMatch(r -> "tracciamento".equals(r.get("tipo").getAsString()));
  }

  // -------------------------------------------------------------- old "Pro+ Stratega LLM"

  @Test
  void theOldPlayerTypeWithoutAProfileTurnsNothingOnAsInTheAutoplay() {
    final GameProperties props = registeredOld().getProperties();

    assertThat(StrategaInterruttori.accesi(props, "Allies")).isEmpty();
    assertThat(StrategaInterruttori.accesi(props, "Axis")).isEmpty();
    assertThat(Stratega.senzaLlm(props, "Allies")).isFalse();
  }

  @Test
  void theOldPlayerTypeReadsTheBoxesSavedByThePanel() throws IOException {
    final ProfiloStratega p = ProfiloStratega.carica();
    p.setAlleatiConsigliati(true);
    p.setAsseConsigliato(true);
    p.salva();

    final GameProperties props = registeredOld().getProperties();

    assertThat(Set.copyOf(StrategaInterruttori.accesi(props, "Allies"))).isEqualTo(EIGHT);
    assertThat(Set.copyOf(StrategaInterruttori.accesi(props, "Axis"))).isEqualTo(AXIS);
  }

  // ------------------------------------------------------------ step P15: ponte_alleato

  @Test
  void theBoxOnTurnsOnTheEightSwitchesReadByTheAiInstances() {
    final GameData data = TestMapGameData.GLOBAL1940.getGameData();
    for (final String n : NATIONS) {
      new ProPlusEuropa1940Ai(n, ProPlusEuropa1940Ai.PLAYER_LABEL)
          .registra(data, data.getPlayerList().getPlayerId(n));
    }

    assertThat(Set.copyOf(StrategaInterruttori.accesi(data.getProperties(), "Allies")))
        .isEqualTo(EIGHT);
    for (final String n : List.of("Americans", "British", "Russians")) {
      assertThat(
              LevePv1.accesa(
                  data, data.getPlayerList().getPlayerId(n), StrategaInterruttori.PONTE_ALLEATO))
          .as(n)
          .isTrue();
    }
    assertThat(StrategaInterruttori.accesi(data.getProperties(), "Allies"))
        .doesNotContain("usa_carico", "capitale_oltranza");
  }

  @Test
  void aGameSavedWithTheSevenGetsPonteAlleatoAfterLoading() throws Exception {
    final GameData data = TestMapGameData.GLOBAL1940.getGameData();
    final GameProperties props = data.getProperties();
    final Set<String> seven = new java.util.HashSet<>(EIGHT);
    seven.remove("ponte_alleato");
    StrategaInterruttori.accendi(props, "Allies", String.join(",", seven));
    final byte[] bytes = IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, data));
    final GameData loaded = IoUtils.readFromMemory(bytes, GameDataManager::loadGame).orElseThrow();
    assertThat(StrategaInterruttori.accesi(loaded.getProperties(), "Allies"))
        .doesNotContain("ponte_alleato");

    for (final String n : NATIONS) {
      new ProPlusEuropa1940Ai(n, ProPlusEuropa1940Ai.PLAYER_LABEL)
          .registra(loaded, loaded.getPlayerList().getPlayerId(n));
    }

    assertThat(Set.copyOf(StrategaInterruttori.accesi(loaded.getProperties(), "Allies")))
        .isEqualTo(EIGHT);
    final byte[] again = IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, loaded));
    final GameData reloaded =
        IoUtils.readFromMemory(again, GameDataManager::loadGame).orElseThrow();
    assertThat(Set.copyOf(StrategaInterruttori.accesi(reloaded.getProperties(), "Allies")))
        .isEqualTo(EIGHT);
  }

  @Test
  void aPf1ProfileWithTheBoxOnTurnsOnPonteAlleato() throws IOException {
    oldProfile(
        """
        pannello=pf1
        alleati_consigliati=si
        asse_consigliato=no
        usa_proporzione=si
        taranto=si
        """);

    final ProfiloStratega p = ProfiloStratega.carica();

    assertThat(p.alleatiConsigliati()).isTrue();
    assertThat(p.asseConsigliato()).isFalse();
    assertThat(p.ponteAlleato()).isTrue();
    assertThat(
            Set.copyOf(
                StrategaInterruttori.accesi(registeredEuropa1940().getProperties(), "Allies")))
        .isEqualTo(EIGHT);
    assertThat(Set.copyOf(StrategaInterruttori.accesi(registeredOld().getProperties(), "Allies")))
        .contains("ponte_alleato");
  }

  @Test
  void aPf1ProfileWithTheBoxOffKeepsPonteAlleatoOff() throws IOException {
    oldProfile(
        """
        pannello=pf1
        alleati_consigliati=no
        asse_consigliato=si
        """);

    final ProfiloStratega p = ProfiloStratega.carica();

    assertThat(p.ponteAlleato()).isFalse();
    assertThat(StrategaInterruttori.accesi(registeredEuropa1940().getProperties(), "Allies"))
        .isEmpty();
  }

  // ------------------------------------------- step P16b: germania_veloce and guerra_russia_r3

  @Test
  void theAxisBoxSetsTheShare90UnlessTheGameHasOne() {
    assertThat(LeveP16.quota(registeredEuropa1940().getProperties(), "Axis")).isEqualTo(90.0);

    final GameData data = TestMapGameData.GLOBAL1940.getGameData();
    LeveP16.setQuota(data.getProperties(), "Axis", 70.0);
    for (final String n : NATIONS) {
      Stratega.registraEuropa1940(data, data.getPlayerList().getPlayerId(n), true, true);
    }
    assertThat(LeveP16.quota(data.getProperties(), "Axis")).isEqualTo(70.0);
  }

  @Test
  void aPf1ProfileWithTheAxisBoxOnTurnsOnTheTwoNewSwitches() throws IOException {
    oldProfile(
        """
        pannello=pf1
        alleati_consigliati=no
        asse_consigliato=si
        assedio=si
        """);

    final ProfiloStratega p = ProfiloStratega.carica();

    assertThat(p.asseConsigliato()).isTrue();
    assertThat(p.germaniaVeloce()).isTrue();
    assertThat(p.guerraRussiaR3()).isTrue();
    assertThat(Set.copyOf(StrategaInterruttori.accesi(registeredOld().getProperties(), "Axis")))
        .isEqualTo(AXIS);
    assertThat(
            Set.copyOf(StrategaInterruttori.accesi(registeredEuropa1940().getProperties(), "Axis")))
        .isEqualTo(AXIS);
  }

  @Test
  void anOldProfileLoadsWithTheAxisBoxAndTheTwoNewSwitchesOn() throws IOException {
    oldProfile(
        """
        pannello=p12
        asse_consigliato=no
        assedio=no
        """);

    final ProfiloStratega p = ProfiloStratega.carica();

    assertThat(p.asseConsigliato()).isTrue();
    assertThat(p.germaniaVeloce()).isTrue();
    assertThat(p.guerraRussiaR3()).isTrue();
  }

  @Test
  void aGameSavedWithImpegnoAssedioGetsTheTwoNewSwitchesAfterLoading() throws Exception {
    final GameData data = TestMapGameData.GLOBAL1940.getGameData();
    StrategaInterruttori.accendi(data.getProperties(), "Axis", "impegno,assedio");
    final byte[] bytes = IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, data));
    final GameData loaded = IoUtils.readFromMemory(bytes, GameDataManager::loadGame).orElseThrow();

    for (final String n : NATIONS) {
      new ProPlusEuropa1940Ai(n, ProPlusEuropa1940Ai.PLAYER_LABEL)
          .registra(loaded, loaded.getPlayerList().getPlayerId(n));
    }

    assertThat(Set.copyOf(StrategaInterruttori.accesi(loaded.getProperties(), "Axis")))
        .isEqualTo(AXIS);
    assertThat(LeveP16.quota(loaded.getProperties(), "Axis")).isEqualTo(90.0);
  }

  /**
   * Step P16b: the autoplay configurations G0, G90, G90R are explicit, not the box: the runner
   * writes the profile with "Asse consigliato" off (--profilo-caselle Allies=si,Axis=no), turns on
   * the Axis switches of --stratega-acceso and writes --quota-veloce before the players register.
   * G0 = impegno + assedio only.
   */
  @Test
  void theAutoplayConfigurationsOfP16bAreExplicit() throws IOException {
    final ProfiloStratega p = ProfiloStratega.carica();
    p.setAlleatiConsigliati(true);
    p.setAsseConsigliato(false);
    p.salva();
    final java.util.Map<String, Set<String>> expected =
        java.util.Map.of(
            "impegno+assedio",
            Set.of("impegno", "assedio"),
            "impegno+assedio+germania_veloce",
            Set.of("impegno", "assedio", "germania_veloce"),
            "impegno+assedio+germania_veloce+guerra_russia_r3",
            Set.of("impegno", "assedio", "germania_veloce", "guerra_russia_r3"),
            // 16/12: G90R + the air defence = the box
            "impegno+assedio+germania_veloce+guerra_russia_r3+riparazioni_misurate"
                + "+caccia_intercettori+niente_neutrali",
            AXIS);
    for (final var c : expected.entrySet()) {
      final GameData data = TestMapGameData.GLOBAL1940.getGameData();
      StrategaInterruttori.accendi(data.getProperties(), "Axis", c.getKey().replace('+', ','));
      LeveP16.setQuota(data.getProperties(), "Axis", 90.0);
      final ProfiloStratega read = ProfiloStratega.carica();
      for (final String n : NATIONS) {
        Stratega.registraEuropa1940(
            data,
            data.getPlayerList().getPlayerId(n),
            read.alleatiConsigliati(),
            read.asseConsigliato());
      }

      assertThat(Set.copyOf(StrategaInterruttori.accesi(data.getProperties(), "Axis")))
          .as(c.getKey())
          .isEqualTo(c.getValue());
      assertThat(Set.copyOf(StrategaInterruttori.accesi(data.getProperties(), "Allies")))
          .isEqualTo(EIGHT);
    }
  }

  private void oldProfile(final String text) throws IOException {
    Files.writeString(profile.resolve("stratega.properties"), text, StandardCharsets.UTF_8);
  }

  private static GameData registeredOld() {
    final GameData data = TestMapGameData.GLOBAL1940.getGameData();
    for (final String n : NATIONS) {
      Stratega.registra(data, data.getPlayerList().getPlayerId(n));
    }
    return data;
  }

  private static GameData registeredEuropa1940() {
    final GameData data = TestMapGameData.GLOBAL1940.getGameData();
    final ProfiloStratega p = ProfiloStratega.carica();
    for (final String n : NATIONS) {
      Stratega.registraEuropa1940(
          data, data.getPlayerList().getPlayerId(n), p.alleatiConsigliati(), p.asseConsigliato());
    }
    return data;
  }
}
