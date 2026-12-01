package com.tmansonetto.proposta_app.service;

import com.tmansonetto.proposta_app.dto.PropostaResponseDTO;
import lombok.AllArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

/**
 * Envia propostas atualizadas ao front-end pelo WebSocket.
 *
 * <p>É usado pelo {@code PropostaConcluidaListener}: assim que o resultado da análise de
 * crédito é gravado, a proposta é enviada para a tela, que se atualiza sozinha.
 * Os detalhes da conexão (endpoint {@code /ws}, destinos, origens) ficam em
 * {@code WebSocketConfiguration}.
 *
 * <p>{@code @AllArgsConstructor} (Lombok) gera o construtor pelo qual o Spring injeta
 * o {@link SimpMessagingTemplate}.
 */
@Service
@AllArgsConstructor
public class WebSocketService {

    /**
     * Componente do Spring para enviar mensagens STOMP. É o equivalente, para o WebSocket,
     * do que o {@code RabbitTemplate} é para o RabbitMQ.
     */
    private SimpMessagingTemplate simpMessagingTemplate;

    /**
     * Envia a proposta para o destino {@code /propostas}.
     *
     * <p>O objeto é convertido em JSON e entregue a <b>todos</b> os clientes inscritos nesse
     * destino (é um envio do tipo "broadcast", não para um usuário específico).
     *
     * @param propostaResponseDTO proposta já convertida no formato que o front-end espera
     */
    public void notificar(PropostaResponseDTO propostaResponseDTO) {
     simpMessagingTemplate.convertAndSend("/propostas",propostaResponseDTO);
    }
}
