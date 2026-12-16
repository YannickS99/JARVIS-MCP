package io.github.yannicks99.jarvis_mcp.tools.homeassistant;

import io.github.yannicks99.jarvis_mcp.common.RefreshingCache;
import java.net.http.HttpClient;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/**
 * Verdrahtet das Home-Assistant-Modul. Alles, was dieses Modul braucht, entsteht hier - kein
 * anderes Paket muss angefasst werden, wenn eine weitere Integration dazukommt.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "jarvis-mcp.home-assistant", name = "enabled", havingValue = "true",
        matchIfMissing = true)
public class HomeAssistantConfiguration {

    private static final Logger log = LoggerFactory.getLogger(HomeAssistantConfiguration.class);

    /** Nur diese Domains werden in den Index aufgenommen - alles andere braucht kein Werkzeug. */
    private static final List<String> INDEXED_DOMAINS = List.of("light.", "script.", "scene.");

    @Bean
    HomeAssistantClient homeAssistantClient(HomeAssistantProperties properties, ObjectMapper jsonMapper) {
        return new HomeAssistantClient(restClient(properties), jsonMapper);
    }

    /**
     * Der HTTP-Unterbau dieses Moduls entsteht hier und wird bewusst <em>nicht</em> als Bean
     * veroeffentlicht.
     *
     * <p>{@link HttpClient} und {@link RestClient} sind allgemeine Typen: Sobald ein zweites
     * Tool-Modul eigene anlegt, gibt es zwei Beans desselben Typs, und jede Einspritzung nach Typ
     * wird mehrdeutig - ein neues Modul wuerde also ein bestehendes brechen. Nach aussen gibt jedes
     * Modul deshalb nur seine eigenen Typen ({@link HomeAssistantClient}, die Werkzeuge) heraus.
     */
    private static RestClient restClient(HomeAssistantProperties properties) {
        if (!properties.configured()) {
            log.warn("Home-Assistant-Modul ist aktiv, aber jarvis-mcp.home-assistant.base-url bzw. "
                    + ".token fehlen - die Werkzeuge werden bei jedem Aufruf scheitern.");
        }

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient(properties));
        requestFactory.setReadTimeout(properties.readTimeout());

        return RestClient.builder()
                .requestFactory(requestFactory)
                .baseUrl(properties.baseUrl())
                // Home Assistant verlangt den Bearer-Header ausnahmslos bei jedem REST-Aufruf.
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + properties.token())
                .build();
    }

    /**
     * Ein einziger HTTP-Client fuer alle Aufrufe: Er haelt die Verbindung zu Home Assistant offen,
     * sodass nachfolgende Aufrufe weder TCP- noch TLS-Handshake erneut bezahlen. Genau das macht den
     * Unterschied zwischen einer Lichtschaltung, die sofort sitzt, und einer, die man hoert.
     */
    private static HttpClient httpClient(HomeAssistantProperties properties) {
        return HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                // Virtuelle Threads: Der Client braucht keinen eigenen Pool-Unterbau, und ein
                // wartender Aufruf belegt keinen Betriebssystem-Thread.
                .executor(Executors.newVirtualThreadPerTaskExecutor())
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    @Bean
    HomeAssistantEntityIndex homeAssistantEntityIndex(HomeAssistantClient client,
            HomeAssistantProperties properties) {
        return new HomeAssistantEntityIndex(client, INDEXED_DOMAINS,
                properties.cacheTtl(), properties.minRefreshInterval());
    }

    /**
     * Die Bereiche kommen aus Home Assistant und werden im selben Takt warmgehalten wie die
     * Entitaeten - ein Werkzeugaufruf kostet damit auch hier nur einen Hash-Zugriff.
     */
    @Bean
    RefreshingCache<AreaResolver.AreaIndex> homeAssistantAreaIndex(HomeAssistantClient client,
            HomeAssistantProperties properties) {
        return new RefreshingCache<>("Bereiche", () -> AreaResolver.AreaIndex.of(client.areas()),
                properties.cacheTtl(), properties.minRefreshInterval());
    }

    /** Im selben Takt wie Bereiche und Entitaeten - ein Katalogabruf kostet so keinen Aufruf. */
    @Bean
    RefreshingCache<IdempotentEntities> homeAssistantIdempotentEntities(HomeAssistantClient client,
            HomeAssistantProperties properties) {
        return new RefreshingCache<>("Label " + IdempotentEntities.LABEL,
                () -> new IdempotentEntities(client.labeledEntities(IdempotentEntities.LABEL)),
                properties.cacheTtl(), properties.minRefreshInterval());
    }

    @Bean
    AreaResolver areaResolver(RefreshingCache<AreaResolver.AreaIndex> areaIndex,
            HomeAssistantProperties properties) {

        if (!properties.areas().isEmpty()) {
            log.info("Zusaetzliche Bereichsnamen aus der Konfiguration: {}",
                    properties.areas().stream().flatMap(area -> area.names().stream()).toList());
        }
        return new AreaResolver(areaIndex, properties.areas());
    }

    @Bean
    HomeAssistantTools homeAssistantTools(HomeAssistantClient client, HomeAssistantEntityIndex index,
            AreaResolver areas) {
        return new HomeAssistantTools(client, index, areas);
    }

    /** Nur fuer Clients wie den Lichtbereich eines Satelliten - das Sprachmodell sieht es nicht. */
    @Bean
    LightPanelTools lightPanelTools(HomeAssistantClient client, ObjectMapper jsonMapper) {
        return new LightPanelTools(client, jsonMapper);
    }

    @Bean
    HomeAssistantResources homeAssistantResources(HomeAssistantEntityIndex index, AreaResolver areas,
            RefreshingCache<IdempotentEntities> idempotent, ObjectMapper jsonMapper) {
        return new HomeAssistantResources(index, areas, idempotent, jsonMapper);
    }

    /**
     * Haelt den Entitaeten-Index warm.
     *
     * <p>Der Aufbau laeuft damit immer vor dem ersten Werkzeugaufruf und nicht waehrend eines
     * Werkzeugaufrufs - der Nutzer wartet nie auf {@code /api/states}. Ein erster Lauf direkt nach
     * dem Start uebernimmt das Aufwaermen; er darf scheitern, falls Home Assistant spaeter
     * hochkommt als JARVIS-MCP, denn der naechste Takt holt es nach.
     */
    @Bean
    IndexWarmer indexWarmer(HomeAssistantEntityIndex entities,
            RefreshingCache<AreaResolver.AreaIndex> areas, RefreshingCache<IdempotentEntities> idempotent) {
        return new IndexWarmer(entities, areas, idempotent);
    }

    static class IndexWarmer {

        private static final Logger warmLog = LoggerFactory.getLogger(IndexWarmer.class);

        private final HomeAssistantEntityIndex entities;
        private final RefreshingCache<AreaResolver.AreaIndex> areas;
        private final RefreshingCache<IdempotentEntities> idempotent;

        IndexWarmer(HomeAssistantEntityIndex entities, RefreshingCache<AreaResolver.AreaIndex> areas,
                RefreshingCache<IdempotentEntities> idempotent) {
            this.entities = entities;
            this.areas = areas;
            this.idempotent = idempotent;
        }

        @EventListener(ApplicationReadyEvent.class)
        void warmUp() {
            // In einem eigenen (virtuellen) Thread, damit ein nicht erreichbares Home Assistant den
            // Start nicht um das Verbindungs-Zeitlimit verzoegert.
            Thread.startVirtualThread(() -> {
                refresh();
                // Der erste Lauf sagt ausdruecklich, ob Home Assistant ueberhaupt erreichbar war.
                // Ohne diese Zeile startet der Dienst fehlerfrei und die Werkzeuge scheitern
                // trotzdem bei jedem Aufruf - die Ursache liegt dann ausserhalb der Anwendung
                // (Netz, Firewall, Token) und soll im Log stehen, nicht erst im Fehlerfall.
                try {
                    List<String> names = areas.get().names();
                    warmLog.info("Home Assistant erreichbar, {} Bereiche gefunden: {}",
                            names.size(), names.isEmpty() ? "(keine)" : String.join(", ", names));
                } catch (RuntimeException ex) {
                    warmLog.warn("Home Assistant ist nicht erreichbar - alle Werkzeuge werden "
                            + "scheitern, bis das behoben ist. Ursache: {}", ex.getMessage());
                    return;
                }
                // Ein falsch geschriebenes Label faellt sonst nie auf: Es wirkt dann schlicht nicht.
                try {
                    Set<String> labeled = idempotent.get().entityIds();
                    warmLog.info("Label {} an {} Entitaeten: {}", IdempotentEntities.LABEL,
                            labeled.size(), labeled.isEmpty() ? "(keine)" : String.join(", ", labeled));
                } catch (RuntimeException ex) {
                    warmLog.warn("Label {} nicht lesbar - der AIService bekommt keine Idempotenz-Zusagen "
                            + "fuer Routinen. Ursache: {}", IdempotentEntities.LABEL, ex.getMessage());
                }
            });
        }

        @Scheduled(fixedDelayString = "${jarvis-mcp.home-assistant.cache-ttl:60s}",
                initialDelayString = "${jarvis-mcp.home-assistant.cache-ttl:60s}")
        void refresh() {
            entities.refreshQuietly();
            areas.refreshQuietly();
            idempotent.refreshQuietly();
        }
    }
}
