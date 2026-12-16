package io.github.yannicks99.jarvis_mcp.common;

import java.util.List;
import java.util.Map;
import org.springframework.ai.mcp.annotation.context.MetaProvider;

/**
 * Kennzeichnet ein Werkzeug, das nur Clients aufrufen, nie das Sprachmodell - ueber {@code _meta},
 * denselben Platz, ueber den die Vault-Werkzeuge dem Arbeitsmodus zugeordnet sind.
 *
 * <p>Der JARVIS-AIService bietet ein Werkzeug nur in den Modi an, die unter
 * {@code "jarvis/modes"} stehen; ohne Eintrag gilt es ueberall. Eine <em>leere</em> Liste heisst
 * deshalb: in keinem Modus. Das Modell sieht das Werkzeug nie, der semantische Cache auch nicht
 * (er bekommt dieselbe Liste), aber der AIService selbst kann es aufrufen - etwa
 * {@code list_lights} fuer die Licht-Kacheln eines Satelliten mit Display (Anforderungskatalog
 * JARVIS-Satellite-Display, FA-75). Ein solches Werkzeug kostet damit keinen Platz in den
 * Werkzeug-Schemas und kann keine unnoetigen Aufrufe ausloesen.
 *
 * <p>Wird per Reflexion angelegt ({@code @McpTool(metaProvider = ...)}) - deshalb oeffentlich und
 * mit parameterlosem Konstruktor.
 */
public class ClientsOnly implements MetaProvider {

    /** Der Schluessel, den der AIService liest ({@code tools.mcp_provider.MODES_META_KEY}). */
    public static final String MODES_KEY = "jarvis/modes";

    @Override
    public Map<String, Object> getMeta() {
        return Map.of(MODES_KEY, List.of());
    }
}
