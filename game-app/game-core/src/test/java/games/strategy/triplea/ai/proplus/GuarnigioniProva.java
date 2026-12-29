package games.strategy.triplea.ai.proplus;

import games.strategy.engine.data.Unit;
import java.util.Collection;

/** Declares units as garrisons of {@code tieni_testa}, for the tests of the Pro AI's package. */
public final class GuarnigioniProva {
  private GuarnigioniProva() {}

  public static void dichiara(final ProPlusTuning tuning, final Collection<Unit> units) {
    units.forEach(u -> tuning.p6a().rete.tenuta.add(u.getId().toString()));
  }
}
