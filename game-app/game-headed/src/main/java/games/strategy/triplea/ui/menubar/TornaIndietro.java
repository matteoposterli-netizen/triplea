package games.strategy.triplea.ui.menubar;

import games.strategy.engine.framework.ServerGame;
import games.strategy.triplea.ui.TripleAFrame;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.util.List;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import org.triplea.proplus.LineaDelTempo;

/**
 * Pro+ menu "Torna indietro...": lists the points of the "linea del tempo" of the current local
 * game and restarts the game from the chosen one (the current game is closed, the save is loaded
 * and started again with the same players).
 */
final class TornaIndietro {
  private static final String TITOLO = "Torna indietro";

  private TornaIndietro() {}

  static void mostra(final TripleAFrame frame) {
    if (!(frame.getGame() instanceof ServerGame game) || game.getLineaDelTempo().isEmpty()) {
      return;
    }
    final List<LineaDelTempo.Voce> voci = game.getLineaDelTempo().get().voci(game.getData());
    if (voci.isEmpty()) {
      JOptionPane.showMessageDialog(
          frame,
"""
Non ci sono ancora punti di ripartenza.
Il gioco ne salva uno all'inizio di ogni tua fase e all'inizio del turno di ogni nazione AI.""",
          TITOLO,
          JOptionPane.INFORMATION_MESSAGE);
      return;
    }
    final JList<LineaDelTempo.Voce> lista = new JList<>(voci.toArray(LineaDelTempo.Voce[]::new));
    lista.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    lista.setSelectedIndex(0);
    lista.setCellRenderer(
        new DefaultListCellRenderer() {
          private static final long serialVersionUID = 1L;

          @Override
          public Component getListCellRendererComponent(
              final JList<?> list,
              final Object value,
              final int index,
              final boolean isSelected,
              final boolean cellHasFocus) {
            final Object testo =
                value instanceof LineaDelTempo.Voce v ? v.etichetta() : String.valueOf(value);
            return super.getListCellRendererComponent(list, testo, index, isSelected, cellHasFocus);
          }
        });
    final JScrollPane scroll = new JScrollPane(lista);
    scroll.setPreferredSize(new Dimension(460, 320));
    final JPanel pannello = new JPanel(new BorderLayout(0, 8));
    pannello.add(
        new JLabel("Scegli da dove ripartire (inizio della fase, il piu' recente in alto):"),
        BorderLayout.NORTH);
    pannello.add(scroll, BorderLayout.CENTER);
    final String[] opzioni = {"Riparti da qui", "Annulla"};
    final int scelta =
        JOptionPane.showOptionDialog(
            frame,
            pannello,
            TITOLO,
            JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.PLAIN_MESSAGE,
            null,
            opzioni,
            opzioni[0]);
    final LineaDelTempo.Voce voce = lista.getSelectedValue();
    if (scelta != 0 || voce == null) {
      return;
    }
    final int conferma =
        JOptionPane.showConfirmDialog(
            frame,
            "La partita riparte da:\n"
                + voce.etichetta()
                +
"""


Quello che e' successo dopo verra' perso.
"""
                + "(Se vuoi tenerlo, annulla e salva prima con File > Save.)",
            TITOLO,
            JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.WARNING_MESSAGE);
    if (conferma != JOptionPane.OK_OPTION) {
      return;
    }
    LineaDelTempo.richiediRipresa(voce.file());
    game.stopGame();
  }
}
