package org.triplea.proplus.autoplay;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

class ConfrontoP16Test {

  /**
   * Step P16b: the configurations written explicitly (Axis box off, the switches in
   * --stratega-acceso, impegno + assedio included) get the same codes as P16's (box on).
   */
  @Test
  void theExplicitConfigurationsOfP16bHaveTheCodesOfP16() {
    assertThat(ConfrontoP16.codice(game("impegno+assedio"))).isEqualTo("G0");
    assertThat(ConfrontoP16.codice(game("impegno+assedio+germania_veloce"))).isEqualTo("G90");
    assertThat(ConfrontoP16.codice(game("impegno+assedio+germania_veloce+guerra_russia_r3")))
        .isEqualTo("G90R");
    assertThat(ConfrontoP16.codice(game(""))).isEqualTo("G0");
    assertThat(ConfrontoP16.codice(game("impegno+assedio+italia_est"))).isNull();
  }

  private static JsonObject game(final String axis) {
    final JsonObject p = new JsonObject();
    p.addProperty("fino_a_vittoria", true);
    final JsonObject tipi = new JsonObject();
    tipi.addProperty("Axis", AutoplayOptions.EUROPA1940);
    tipi.addProperty("Allies", AutoplayOptions.EUROPA1940);
    p.add("tipi", tipi);
    final JsonObject quota = new JsonObject();
    quota.addProperty("Axis", 90);
    p.add("quota_veloce", quota);
    final JsonObject acceso = new JsonObject();
    acceso.addProperty("Axis", axis);
    p.add("stratega_acceso", acceso);
    final JsonObject json = new JsonObject();
    json.add("parametri", p);
    return json;
  }
}
