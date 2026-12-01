package com.tmansonetto.proposta_app.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * Configuração do WebSocket (STOMP sobre SockJS).
 *
 * <p><b>Por que WebSocket?</b> No HTTP comum, quem inicia a conversa é sempre o cliente:
 * o servidor só responde. Mas o resultado da análise de crédito chega depois, de forma
 * assíncrona (via RabbitMQ). Com o WebSocket, a conexão fica aberta e o <b>servidor</b>
 * consegue "empurrar" a proposta atualizada para o front-end assim que ela chega,
 * sem que a tela precise ficar perguntando de tempos em tempos (polling).
 *
 * <p>Peças envolvidas:
 * <ul>
 *   <li><b>WebSocket</b>: o canal de comunicação nos dois sentidos;</li>
 *   <li><b>STOMP</b>: um protocolo simples de mensagens que roda por cima do WebSocket e traz
 *       a ideia de "destinos" (parecidos com tópicos) em que o cliente se inscreve;</li>
 *   <li><b>SockJS</b>: uma alternativa automática (fallback) para quando o WebSocket puro
 *       não está disponível, por exemplo por causa de um proxy.</li>
 * </ul>
 *
 * <p>Fluxo completo: o front abre a conexão em {@code http://localhost:8080/ws} e se inscreve
 * no destino {@code /propostas}. Quando o {@code PropostaConcluidaListener} recebe o resultado
 * da análise, o {@code WebSocketService} envia a proposta para {@code /propostas} e o broker
 * a entrega a todos os inscritos. Sem este endpoint, o servidor responderia 404 e o front
 * ficaria tentando reconectar.
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfiguration implements WebSocketMessageBrokerConfigurer {

    /**
     * Registra o endpoint {@code /ws}, onde o front-end abre a conexão.
     *
     * <p>{@code setAllowedOriginPatterns} cumpre aqui o papel do CORS: o
     * {@code CorsConfiguration} vale só para os endpoints REST, então as origens do
     * WebSocket são liberadas separadamente. O padrão {@code http://localhost:*} aceita
     * qualquer porta (ex.: 4200 do Angular).
     */
    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws")
                .setAllowedOriginPatterns("http://localhost", "http://localhost:*")
                .withSockJS();
    }

    /**
     * Configura o broker de mensagens do WebSocket.
     *
     * <ul>
     *   <li>{@code enableSimpleBroker("/propostas", "/topic")}: liga um broker simples,
     *       em memória, que entrega aos inscritos as mensagens enviadas para destinos que
     *       começam com esses prefixos. (Não confunda com o RabbitMQ: este broker vive
     *       dentro da própria aplicação e só serve ao WebSocket.)</li>
     *   <li>{@code setApplicationDestinationPrefixes("/app")}: mensagens que o <b>cliente</b>
     *       enviar para destinos começando com {@code /app} seriam tratadas por métodos
     *       {@code @MessageMapping} desta aplicação. Hoje o front só recebe mensagens,
     *       então esse prefixo ainda não é usado.</li>
     * </ul>
     */
    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/propostas", "/topic");
        registry.setApplicationDestinationPrefixes("/app");
    }
}
