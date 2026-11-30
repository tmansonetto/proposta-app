package com.tmansonetto.proposta_app;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * Teste de "fumaça" (smoke test) da aplicação.
 *
 * <p>{@code @SpringBootTest} sobe a aplicação inteira, como se ela estivesse rodando de verdade.
 * O perfil {@code test} ({@code application-test.properties}) troca o PostgreSQL por um banco
 * H2 em memória, para que o build não dependa de um banco externo nem da variável {@code DB_PASSWORD}.
 */
@SpringBootTest
@ActiveProfiles("test")
class PropostaAppApplicationTests {

	/**
	 * Verifica se o contexto do Spring carrega sem erros. O método é vazio de propósito:
	 * se algum bean estiver mal configurado, o teste falha antes mesmo de chegar aqui.
	 */
	@Test
	void contextLoads() {
	}

}
