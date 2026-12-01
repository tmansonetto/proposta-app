package com.tmansonetto.proposta_app.repository;

import com.tmansonetto.proposta_app.entity.Proposta;
import com.tmansonetto.proposta_app.entity.Usuario;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Testes do {@link PropostaRepository} contra um banco de verdade (H2 em memória).
 *
 * <p>Diferente dos testes com Mockito, aqui o SQL é realmente executado. Isso é importante
 * para consultas nativas ({@code nativeQuery = true}): um nome de coluna errado não é
 * detectado na compilação, só quando a consulta roda no banco.
 *
 * <p>{@code @DataJpaTest} sobe apenas a parte de JPA da aplicação (entidades, repositórios e
 * banco), o que é bem mais rápido que um {@code @SpringBootTest}. Cada teste roda dentro de
 * uma transação que é desfeita (rollback) no final, então um teste não interfere no outro.
 */
@DataJpaTest
@ActiveProfiles("test")
class PropostaRepositoryTest {

    @Autowired
    private PropostaRepository propostaRepository;

    /**
     * Acesso direto ao JPA durante o teste. Usado aqui para limpar o cache do JPA
     * (o "contexto de persistência"), obrigando a próxima leitura a ir ao banco.
     */
    @Autowired
    private TestEntityManager entityManager;

    /** Salva uma proposta ainda não analisada e devolve o seu {@code id}. */
    private Long salvarPropostaPendente() {
        Proposta proposta = new Proposta();
        proposta.setValorSolicitado(10000.0);
        proposta.setPrazoPagamento(12);
        proposta.setUsuario(new Usuario());
        return propostaRepository.save(proposta).getId();
    }

    /**
     * Cenário: o resultado da análise é gravado com o UPDATE nativo.
     * Esperado: ao ler a proposta de novo do banco, ela traz a aprovação e a observação.
     */
    @Test
    void atualizarProposta_gravaAprovacaoEObservacaoNoBanco() {
        Long id = salvarPropostaPendente();

        propostaRepository.atualizarProposta(id, true, "Renda compatível");
        // O UPDATE nativo vai direto ao banco, sem passar pelo cache do JPA.
        // Sem o clear(), o findById devolveria a cópia antiga que ficou no cache.
        entityManager.clear();

        Proposta atualizada = propostaRepository.findById(id).orElseThrow();
        assertThat(atualizada.getAprovado()).isTrue();
        assertThat(atualizada.getObservacao()).isEqualTo("Renda compatível");
    }

    /**
     * Cenário: a análise ainda não tem resultado ({@code null}).
     * Esperado: o UPDATE aceita {@code null} sem lançar exceção.
     */
    @Test
    void atualizarProposta_aceitaAprovadoNulo() {
        Long id = salvarPropostaPendente();

        propostaRepository.atualizarProposta(id, null, null);
        entityManager.clear();

        assertThat(propostaRepository.findById(id).orElseThrow().getAprovado()).isNull();
    }

    /**
     * Cenário: uma proposta integrada e outra pendente no banco.
     * Esperado: o query method {@code findAllByIntegradaIsFalse} devolve só a pendente.
     */
    @Test
    void findAllByIntegradaIsFalse_retornaSomenteAsPendentes() {
        Long pendente = salvarPropostaPendente();
        Proposta integrada = propostaRepository.findById(salvarPropostaPendente()).orElseThrow();
        integrada.setIntegrada(true);
        propostaRepository.save(integrada);

        assertThat(propostaRepository.findAllByIntegradaIsFalse())
                .extracting(Proposta::getId)
                .containsExactly(pendente);
    }
}
