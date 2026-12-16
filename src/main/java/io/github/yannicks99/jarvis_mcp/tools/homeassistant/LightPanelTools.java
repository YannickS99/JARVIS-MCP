package io.github.yannicks99.jarvis_mcp.tools.homeassistant;

import io.github.yannicks99.jarvis_mcp.common.ClientsOnly;
import java.util.Comparator;
import java.util.List;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpTool.McpAnnotations;
import tools.jackson.databind.ObjectMapper;

/**
 * Werkzeuge fuer die Licht-Kacheln eines Satelliten mit Display - aufgerufen vom JARVIS-AIService,
 * nie vom Sprachmodell (Anforderungskatalog JARVIS-Satellite-Display, FA-72 bis FA-76).
 *
 * <p>Anders als {@link HomeAssistantTools} liefern sie keine Saetze, sondern JSON: Der Empfaenger
 * ist ein Programm, das daraus Kacheln baut. Das Sprachmodell bekommt sie nicht zu sehen - dafuer
 * sorgt {@link ClientsOnly} ({@code "jarvis/modes": []}). Geschaltet wird ueber das bestehende
 * {@code set_light_power}, das dafuer auch die {@code entity_id} aus {@code list_lights} versteht.
 *
 * <p>Die Logik fuer Home Assistant bleibt hier (Zustaendigkeitstrennung): Der AIService kennt Home
 * Assistant nicht, der Satellit haelt keinen Token (AD-09).
 */
public class LightPanelTools {

    private final HomeAssistantClient client;
    private final ObjectMapper jsonMapper;

    public LightPanelTools(HomeAssistantClient client, ObjectMapper jsonMapper) {
        this.client = client;
        this.jsonMapper = jsonMapper;
    }

    /**
     * Ein Eintrag, wie ihn {@code list_lights} liefert - dieselben Feldnamen wie {@code lights.state}
     * im Protokoll zwischen Satellit und AIService, damit dort nichts umzubenennen ist.
     *
     * @param area Anzeigename des Bereichs, {@code null} ohne Zuordnung
     */
    record Entry(String id, String name, String area, List<String> features, String state) {

        static Entry of(HomeAssistantLight light) {
            return new Entry(light.entityId(), light.name(),
                    light.areaName().isBlank() ? null : light.areaName(), light.features(), light.state());
        }
    }

    record Listing(List<Entry> lights) {
    }

    @McpTool(name = "list_lights",
            metaProvider = ClientsOnly.class,
            annotations = @McpAnnotations(readOnlyHint = true, idempotentHint = true,
                    destructiveHint = false, openWorldHint = false),
            description = """
                    Nur fuer Clients, nicht fuer das Sprachmodell: alle Lichter aus Home Assistant \
                    mit Kennung, Name, Bereich, Faehigkeiten und Zustand, als JSON \
                    {"lights": [{"id", "name", "area", "features", "state"}]}. Frisch bei jedem \
                    Aufruf; geschaltet wird mit set_light_power und der Kennung als light.""")
    public String listLights() {
        List<Entry> entries = client.lights().stream()
                .map(Entry::of)
                // Feste Reihenfolge: Dieselbe Lage soll dieselbe Antwort ergeben, sonst sieht ein
                // Client bei jedem Nachfragen eine "Aenderung".
                .sorted(Comparator.comparing(Entry::id))
                .toList();
        return jsonMapper.writeValueAsString(new Listing(entries));
    }
}
