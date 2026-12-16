package io.github.yannicks99.jarvis_mcp.tools.homeassistant;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Ein Licht, wie es die Licht-Kacheln eines Satelliten mit Display brauchen: Zustand, Bereich und
 * was es kann (Anforderungskatalog JARVIS-Satellite-Display, FA-43, FA-45, FA-73).
 *
 * <p>Wie {@link HomeAssistantLightStatus} wird es bei jedem Abruf frisch geholt - die Kacheln sollen
 * zeigen, was gerade ist, nicht was vor einer Minute war.
 *
 * @param entityId   technische Kennung, z. B. {@code light.stehlampe}
 * @param name       Anzeigename aus Home Assistant
 * @param state      Rohzustand: {@code on}, {@code off}, {@code unavailable} oder {@code unknown}
 * @param areaName   Anzeigename des Bereichs, leer ohne Zuordnung
 * @param colorModes {@code supported_color_modes} aus Home Assistant, z. B. {@code ["brightness"]};
 *                   leer, wenn das Licht nichts meldet (etwa weil es gerade nicht erreichbar ist)
 */
public record HomeAssistantLight(String entityId, String name, String state, String areaName,
        List<String> colorModes) {

    /** Farbmodi, die eine Farbe einstellen - im Gegensatz zu {@code color_temp} (nur Weisston). */
    private static final Set<String> COLOR_MODES = Set.of("hs", "xy", "rgb", "rgbw", "rgbww");

    public HomeAssistantLight {
        colorModes = colorModes == null ? List.of() : List.copyOf(colorModes);
    }

    /**
     * Was das Licht kann, in den Begriffen der Kachel-Vorlagen: {@code onoff} immer, dazu
     * {@code brightness}, {@code color_temp} und {@code color}, soweit Home Assistant sie meldet.
     *
     * <p>Jeder Farbmodus ausser {@code onoff} bringt Helligkeit mit - so beschreibt es Home
     * Assistant fuer {@code supported_color_modes}. Geschaltet wird in v1 nur an und aus; die
     * uebrigen Faehigkeiten stehen schon hier, damit der Satellit spaeter die passende Kachel
     * waehlen kann, ohne dass sich an diesem Werkzeug etwas aendert.
     */
    public List<String> features() {
        List<String> features = new ArrayList<>(4);
        features.add("onoff");
        boolean dimmable = colorModes.stream().anyMatch(mode -> !mode.equals("onoff") && !mode.equals("unknown"));
        if (dimmable) {
            features.add("brightness");
        }
        if (colorModes.contains("color_temp")) {
            features.add("color_temp");
        }
        if (colorModes.stream().anyMatch(COLOR_MODES::contains)) {
            features.add("color");
        }
        return List.copyOf(features);
    }
}
