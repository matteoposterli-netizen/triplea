package games.strategy.engine.framework.startup.ui.panels.main;

import games.strategy.engine.framework.startup.launcher.ILauncher;
import games.strategy.engine.framework.startup.ui.LocalSetupPanel;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.GameSelectorModel;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.GameSelectorPanel;
import games.strategy.engine.framework.ui.background.WaitWindow;
import java.util.Optional;
import java.util.function.Consumer;
import javax.annotation.Nonnull;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import lombok.AllArgsConstructor;
import org.triplea.game.startup.SetupModel;
import org.triplea.java.ThreadRunner;
import org.triplea.proplus.LineaDelTempo;

/**
 * Can be used to create a {@link MainPanel} UI component class, which is a UI holder. The final
 * contents are added to {@link MainPanel} and we set up listeners so that we can change screens by
 * swapping the contents rendered by {@link MainPanel}.
 */
@AllArgsConstructor
public class MainPanelBuilder {

  private final Runnable quitAction;

  /** Creates a MainPanel instance and configures screen transition listeners. */
  public MainPanel buildMainPanel(
      final HeadedServerSetupModel headedServerSetupModel,
      final GameSelectorModel gameSelectorModel) {
    final GameSelectorPanel gameSelectorPanel = new GameSelectorPanel(gameSelectorModel);
    gameSelectorModel.addObserver(gameSelectorPanel);

    final MainPanel mainPanel =
        new MainPanel(
            quitAction,
            gameSelectorPanel,
            getMainPanelLaunchAction(headedServerSetupModel),
            Optional.ofNullable(headedServerSetupModel.getPanel())
                .map(SetupModel::getChatModel)
                .orElse(null),
            headedServerSetupModel::showSelectType);
    headedServerSetupModel.setPanelChangeListener(mainPanel::setSetupPanel);
    gameSelectorModel.addObserver((observable, arg) -> mainPanel.updatePlayButtonState());
    // Pro+ "Torna indietro": once the chosen save is loaded, press "Play" for the user (queued on
    // the event thread after the setup panel has laid out the players of the loaded save)
    final Consumer<MainPanel> launchAction = getMainPanelLaunchAction(headedServerSetupModel);
    LineaDelTempo.setAvvioRipresa(
        () ->
            SwingUtilities.invokeLater(
                () ->
                    SwingUtilities.invokeLater(
                        () -> {
                          // only a local game is started again; otherwise the save stays loaded
                          if (headedServerSetupModel.getPanel() instanceof LocalSetupPanel
                              && headedServerSetupModel.getPanel().canGameStart()) {
                            launchAction.accept(mainPanel);
                          }
                        })));
    return mainPanel;
  }

  public static @Nonnull Consumer<MainPanel> getMainPanelLaunchAction(
      HeadedServerSetupModel headedServerSetupModel) {
    return uiPanel -> {
      final var setupPanel = headedServerSetupModel.getPanel();
      setupPanel.getLauncher().ifPresent(launcher -> launch(uiPanel, launcher));
      setupPanel.postStartGame();
    };
  }

  private static void launch(MainPanel uiPanel, ILauncher launcher) {
    final WaitWindow gameLoadingWindow = new WaitWindow();
    final var frame = JOptionPane.getFrameForComponent(uiPanel);
    gameLoadingWindow.setLocationRelativeTo(frame);
    gameLoadingWindow.setVisible(true);
    gameLoadingWindow.showWait();
    frame.setVisible(false);
    ThreadRunner.runInNewThread(
        () -> {
          try {
            launcher.launch();
          } finally {
            gameLoadingWindow.doneWait();
          }
        });
  }
}
