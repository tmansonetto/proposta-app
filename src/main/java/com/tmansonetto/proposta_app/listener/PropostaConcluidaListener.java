package com.tmansonetto.proposta_app.listener;

import com.tmansonetto.proposta_app.dto.PropostaResponseDTO;
import com.tmansonetto.proposta_app.entity.Proposta;
import com.tmansonetto.proposta_app.mapper.PropostaMapper;
import com.tmansonetto.proposta_app.repository.PropostaRepository;
import com.tmansonetto.proposta_app.service.WebSocketService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Consumidor (listener) do RabbitMQ que recebe o resultado da análise de crédito.
 *
 * <p>É a "volta" do fluxo: o proposta-app publica a proposta em {@code proposta-pendente.ex},
 * o microsserviço de análise de crédito a avalia e publica o resultado em
 * {@code proposta-concluida.ex}. A cópia que chega na fila {@code proposta-concluida.ms-proposta}
 * é entregue a esta classe, que grava o resultado no banco e avisa o front-end.
 *
 * <p>Sobre a injeção de dependências: aqui foi usado {@code @Autowired} direto nos campos
 * (injeção por atributo). Funciona, mas a injeção pelo construtor, usada nas outras classes,
 * costuma ser preferida: deixa as dependências explícitas e facilita criar a classe em
 * testes unitários sem o Spring.
 */
@Component
public class PropostaConcluidaListener {

    /** Logger usado para registrar mensagens que precisaram ser ignoradas. */
    private static final Logger logger = LoggerFactory.getLogger(PropostaConcluidaListener.class);

    /** Acesso ao banco: usado para buscar a proposta original e salvar o resultado. */
    @Autowired
    private PropostaRepository propostaRepository;

    /** Envia a proposta atualizada ao front-end pelo WebSocket. */
    @Autowired
    private WebSocketService webSocketService;

    /**
     * Processa cada mensagem que chega na fila de propostas concluídas.
     *
     * <p>{@code @RabbitListener} faz o Spring ficar "escutando" a fila e chamar este método
     * automaticamente a cada mensagem. O nome da fila vem do {@code application.properties}
     * ({@code rabbitmq.queue.proposta.concluida}). O JSON da mensagem é convertido em
     * {@link Proposta} pelo {@code JacksonJsonMessageConverter} (o {@code @JsonAlias} da
     * entidade cuida do campo que chega com o nome {@code aprovada}).
     *
     * <p>Passo a passo:
     * <ol>
     *   <li>busca no banco a proposta com o mesmo {@code id}. A mensagem não é salva
     *       diretamente porque ela pode não trazer todos os campos (ex.: o usuário);
     *       copiamos só o que a análise produziu: {@code aprovado} e {@code observacao};</li>
     *   <li>salva a proposta atualizada (um UPDATE, já que ela tem {@code id});</li>
     *   <li>converte em DTO e envia ao front-end pelo WebSocket.</li>
     * </ol>
     *
     * <p>{@code ifPresentOrElse} trata os dois casos do {@code Optional} devolvido por
     * {@code findById}: a primeira lambda roda se a proposta existir; a segunda, se não existir.
     * Neste último caso (ex.: o banco foi recriado pelo {@code ddl-auto=create-drop}) apenas
     * registramos um aviso: a mensagem é consumida normalmente e não vai para a DLQ.
     *
     * <p>Se este método lançar uma exceção, o Spring tenta de novo (retry configurado no
     * {@code application.properties}) e, após a última tentativa, a mensagem é rejeitada e
     * vai para a DLQ {@code proposta-concluida.dlq}.
     *
     * @param propostaAnalisada proposta recebida da fila, com o resultado da análise
     */
    @RabbitListener(queues = "${rabbitmq.queue.proposta.concluida}")
    public void propostaConcluidaMsPropostaConcluida(Proposta propostaAnalisada) {
        propostaRepository.findById(propostaAnalisada.getId()).ifPresentOrElse(proposta -> {
            proposta.setAprovado(propostaAnalisada.getAprovado());
            proposta.setObservacao(propostaAnalisada.getObservacao());
            propostaRepository.save(proposta);
            PropostaResponseDTO propostaResponseDTO = PropostaMapper.INSTANCE.convertEntityToDto(proposta);
            webSocketService.notificar(propostaResponseDTO);
        }, () -> logger.warn("Proposta {} não encontrada; mensagem de análise ignorada.", propostaAnalisada.getId()));
    }
}
