package cl.entrenos.activity.service;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrganizationPostContentPolicyTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "Préstamos de dinero",
            "Créditos personales",
            "Financiamiento rápido",
            "Adelanto de efectivo",
            "Anticipo de sueldo",
            "Solicita dinero por chat",
            "Educación financiera: solicita tu crédito por WhatsApp",
            "Solicita dinero en https://ejemplo.cl"
    })
    void shouldRejectProhibitedFinancialContent(String content) {

        assertThatThrownBy(() ->
                OrganizationPostContentPolicy.validate(
                        "body",
                        content
                )
        ).isInstanceOf(InvalidOrganizationPostException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Jornada de vacunación",
            "Bonos y apoyos sociales",
            "Taller de prevención de estafas de préstamos",
            "Adelanto de la programación cultural",
            "Préstamo de libros",
            "Créditos académicos",
            "Taller de educación financiera"
    })
    void shouldAcceptCommunityContent(String content) {

        assertThatCode(() ->
                OrganizationPostContentPolicy.validate(
                        "body",
                        content
                )
        ).doesNotThrowAnyException();
    }
}