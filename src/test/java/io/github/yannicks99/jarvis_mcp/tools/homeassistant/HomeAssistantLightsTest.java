package io.github.yannicks99.jarvis_mcp.tools.homeassistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * Die Lichtliste fuer die Kacheln eines Satelliten (Werkzeug {@code list_lights}): ueber HTTP gegen
 * den Stub, damit Antwortformat und Zerlegung zusammen geprueft sind, und die Faehigkeiten aus den
 * Farbmodi von Home Assistant.
 */
class HomeAssistantLightsTest {

    private StubHomeAssistant homeAssistant;
    private HomeAssistantClient client;

    @BeforeEach
    void start() throws IOException {
        homeAssistant = new StubHomeAssistant(StubHomeAssistant.states());
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(HttpClient.newHttpClient());
        factory.setReadTimeout(Duration.ofSeconds(5));
        client = new HomeAssistantClient(RestClient.builder()
                .requestFactory(factory)
                .baseUrl(homeAssistant.baseUrl())
                .build(), JsonMapper.builder().build());
    }

    @AfterEach
    void stop() {
        homeAssistant.close();
    }

    @Test
    @DisplayName("Zustand, Bereich und Farbmodi kommen je Licht zusammen an")
    void readsLights() {
        homeAssistant.lightList(
                StubHomeAssistant.panelLight("light.stehlampe", "Stehlampe", "on", "Wohnzimmer",
                        "[\"color_temp\",\"hs\"]"),
                StubHomeAssistant.panelLight("light.kette", "Lichterkette", "off", "", "[\"onoff\"]"));

        assertThat(client.lights()).containsExactly(
                new HomeAssistantLight("light.stehlampe", "Stehlampe", "on", "Wohnzimmer",
                        List.of("color_temp", "hs")),
                new HomeAssistantLight("light.kette", "Lichterkette", "off", "", List.of("onoff")));
    }

    @Test
    @DisplayName("ein Licht ohne Farbmodi (etwa nicht erreichbar) kann trotzdem an und aus")
    void missingModesMeanOnOff() {
        homeAssistant.lightList(
                StubHomeAssistant.panelLight("light.weg", "Weg", "unavailable", "Garten", "[]"));

        assertThat(client.lights()).singleElement().satisfies(light -> {
            assertThat(light.state()).isEqualTo("unavailable");
            assertThat(light.features()).containsExactly("onoff");
        });
    }

    @Test
    @DisplayName("die Faehigkeiten folgen den Farbmodi: Helligkeit, Weisston, Farbe")
    void featuresFromColorModes() {
        assertThat(light("onoff").features()).containsExactly("onoff");
        assertThat(light("brightness").features()).containsExactly("onoff", "brightness");
        assertThat(light("color_temp").features()).containsExactly("onoff", "brightness", "color_temp");
        assertThat(light("xy").features()).containsExactly("onoff", "brightness", "color");
        assertThat(light("color_temp", "rgbww").features())
                .containsExactly("onoff", "brightness", "color_temp", "color");
        assertThat(light("white").features()).containsExactly("onoff", "brightness");
    }

    @Test
    @DisplayName("kein Licht eingerichtet ist kein Fehler")
    void emptyIsFine() {
        assertThat(client.lights()).isEmpty();
    }

    @Test
    @DisplayName("jede Abfrage fragt Home Assistant - ein Zustand wird nie zwischengespeichert")
    void alwaysAsksHomeAssistant() {
        homeAssistant.lightList(StubHomeAssistant.panelLight("light.a", "Lampe", "off", "Flur", "[]"));
        client.lights();
        homeAssistant.lightList(StubHomeAssistant.panelLight("light.a", "Lampe", "on", "Flur", "[]"));

        assertThat(client.lights()).singleElement().extracting(HomeAssistantLight::state).isEqualTo("on");
    }

    @Test
    @DisplayName("eine unerwartete Antwort wird als solche gemeldet")
    void rejectsGarbage() {
        homeAssistant.lightList("{\"name\":\"ohne Kennung\"}");

        assertThatThrownBy(() -> client.lights())
                .isInstanceOf(HomeAssistantException.class)
                .hasMessageContaining("Unerwartete Antwort");
    }

    private static HomeAssistantLight light(String... modes) {
        return new HomeAssistantLight("light.x", "X", "on", "", List.of(modes));
    }
}
