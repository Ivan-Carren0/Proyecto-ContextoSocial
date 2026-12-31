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
            "Solicita dinero en https://ejemplo.cl",
            "Te presto dinero por WhatsApp",
            "Te ofrezco un préstamo por WhatsApp",
            "Te prestaré efectivo en https://finanzas.ejemplo.cl",
            "Te entregaré un anticipo de efectivo por Telegram",
            "Te facilitaríamos un crédito en https://finanzas.ejemplo.cl",
            "Te doy un préstamo por Telegram",
            "Te damos dinero por WhatsApp",
            "Te financiamos un crédito personal, contáctanos en t.me/finanzas",
            "Te adelanto efectivo por chat",
            "Te anticipo el sueldo por https://ejemplo.cl/solicitud",
            "Solicita un anticipo salarial por WhatsApp"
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
            "Te damos una pensión",
            "Te damos dinero para un apoyo comunitario",
            "Te entregamos recursos para una iniciativa social",
            "Taller de prevención de estafas de préstamos",
            "Adelanto de la programación cultural",
            "Préstamo de libros",
            "Prestar libros por WhatsApp",
            "Créditos académicos",
            "Taller de educación financiera",
            "Taller educativo sobre créditos y préstamos",
            "Talleres educativos de prevención de fraudes relacionados con préstamos"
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
