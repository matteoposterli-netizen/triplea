package games.strategy.engine.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.ServerGame;
import games.strategy.engine.framework.startup.ui.PlayerTypes;
import games.strategy.engine.player.Player;
import games.strategy.net.LocalNoOpMessenger;
import games.strategy.net.Messengers;
import games.strategy.net.websocket.ClientNetworkBridge;
import games.strategy.triplea.settings.ClientSetting;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.triplea.game.server.HeadlessGameServer;
import org.triplea.game.server.HeadlessLaunchAction;
import org.triplea.proplus.LineaDelTempo;

/**
 * Pro+ "linea del tempo" end to end: an all-AI local game writes a point at the start of each
 * nation's turn; a point loaded again resumes the game, which goes on and rewrites the points after
 * it.
 */
final class LineaDelTempoGameTest {
  private static final String MAPPA = "WW2v3-1941.xml";

  @TempDir static Path salvataggi;

  @BeforeAll
  static void setUp() throws IOException {
    GameTestUtils.setUp();
    ClientSetting.saveGamesFolderPath.setValue(salvataggi);
  }

  @Test
  void scriveERiparteDaUnPunto() {
    final GameData data =
        GameParser.parse(Path.of("src", "test", "resources", "map-xmls", MAPPA), false)
            .orElseThrow();
    final ServerGame game = avvia(data);
    game.setUpGameForRunningSteps();
    while (game.getData().getSequence().getRound() == 1) {
      game.runNextStep();
    }
    final LineaDelTempo linea = game.getLineaDelTempo().orElseThrow();
    final List<LineaDelTempo.Voce> voci = linea.voci(game.getData());
    assertThat(voci).isNotEmpty();
    assertThat(voci).allMatch(v -> v.round() == 1);
    assertThat(voci).allMatch(v -> v.fase() == LineaDelTempo.Fase.INIZIO_TURNO);
    assertThat(voci).extracting(LineaDelTempo.Voce::nazione).doesNotHaveDuplicates();
    assertThat(voci).extracting(LineaDelTempo.Voce::nazione).contains("Germans", "Russians");
    game.stopGame();

    // back to the start of the turn of the third nation of the round
    // every point remembers who plays each nation, the first one of the game too
    for (final LineaDelTempo.Voce voce : voci) {
      final GameData punto = GameDataManager.loadGame(voce.file()).orElseThrow();
      assertThat(GamePlayer.currentPlayers(punto).values())
          .as(voce.etichetta())
          .allMatch("Hard (AI)"::equals);
    }
    final LineaDelTempo.Voce scelta = voci.get(voci.size() - 3);
    final GameData caricata = GameDataManager.loadGame(scelta.file()).orElseThrow();
    assertThat(caricata.getSequence().getRound()).isEqualTo(1);
    assertThat(caricata.getSequence().getStep().getPlayerId().getName())
        .isEqualTo(scelta.nazione());
    final ServerGame ripresa = avvia(caricata);
    ripresa.setUpGameForRunningSteps();
    while (ripresa.getData().getSequence().getRound() == 1) {
      ripresa.runNextStep();
    }
    final List<LineaDelTempo.Voce> dopo =
        ripresa.getLineaDelTempo().orElseThrow().voci(ripresa.getData());
    // same game folder, same points (the ones after the chosen one written again)
    assertThat(dopo)
        .extracting(LineaDelTempo.Voce::etichetta)
        .containsExactlyElementsOf(voci.stream().map(LineaDelTempo.Voce::etichetta).toList());
    assertThat(dopo).allMatch(v -> Files.exists(v.file()));
    ripresa.stopGame();
  }

  private static ServerGame avvia(final GameData gameData) {
    final Map<String, PlayerTypes.Type> playerTypes = new HashMap<>();
    for (final var player : gameData.getPlayerList().getPlayers()) {
      playerTypes.put(player.getName(), PlayerTypes.PRO_AI);
    }
    final Set<Player> gamePlayers = gameData.getGameLoader().newPlayers(playerTypes);
    final HeadlessLaunchAction launchAction =
        new HeadlessLaunchAction(mock(HeadlessGameServer.class)) {
          @Override
          public boolean scriveLineaDelTempo() {
            return true;
          }
        };
    final ServerGame game =
        new ServerGame(
            gameData,
            gamePlayers,
            new HashMap<>(),
            new Messengers(new LocalNoOpMessenger()),
            ClientNetworkBridge.NO_OP_SENDER,
            launchAction);
    game.setDelegateAutosavesEnabled(false);
    gameData.getGameLoader().startGame(game, gamePlayers, launchAction, null);
    return game;
  }
}
