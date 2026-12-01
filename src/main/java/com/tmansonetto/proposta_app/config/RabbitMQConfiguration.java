package com.tmansonetto.proposta_app.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configuração do RabbitMQ (filas, exchange, ligações e envio de mensagens).
 *
 * <p><b>Conceitos básicos do RabbitMQ:</b>
 * <ul>
 *   <li><b>Fila (Queue)</b>: "caixa de correio" onde as mensagens ficam guardadas até que
 *       um consumidor (outro microsserviço) as leia;</li>
 *   <li><b>Exchange</b>: "agência dos correios". O produtor (esta aplicação) nunca envia
 *       direto para a fila: envia para a exchange, que decide para quais filas a mensagem vai;</li>
 *   <li><b>Binding</b>: a "ligação" que diz à exchange para quais filas ela deve entregar.</li>
 * </ul>
 *
 * <p>Fluxo desta aplicação (ida e volta):
 * <pre>
 * 1) Proposta criada: o proposta-app publica para a análise de crédito e a notificação
 *                                   ┌─&gt; proposta-pendente.ms-analise-credito
 * proposta-app ─&gt; proposta-pendente.ex (fanout)
 *                                   └─&gt; proposta-pendente.ms-notificacao
 *
 * 2) Proposta analisada: o ms de análise de crédito publica o resultado
 *                                         ┌─&gt; proposta-concluida.ms-proposta  (consumida por este app)
 * analise-credito ─&gt; proposta-concluida.ex (fanout)
 *                                         └─&gt; proposta-concluida.ms-notificacao
 * </pre>
 * Mensagens que falham no consumo vão para as filas de "mensagens mortas" (DLQ),
 * explicadas mais abaixo nesta classe.
 *
 * <p>Cada método anotado com {@code @Bean} cria um objeto que passa a ser gerenciado pelo
 * Spring. {@code @Configuration} indica que esta classe é uma fonte desses beans.
 */
@Configuration
public class RabbitMQConfiguration {

    /** Nome da exchange de propostas pendentes, lido do {@code application.properties}. */
    @Value("${rabbitmq.propostapendente.exchange}")
    private String exchagePropostaPendente;

    /** Nome da exchange de propostas concluídas, lido do {@code application.properties}. */
    @Value("${rabbitmq.propostaconcluida.exchange}")
    private String exchagePropostaConcluida;

    /**
     * Fila de propostas pendentes consumida pelo microsserviço de análise de crédito.
     *
     * <ul>
     *   <li>{@code durable}: a fila sobrevive a uma reinicialização do RabbitMQ;</li>
     *   <li>{@code deadLetterExchange(...)}: define o argumento {@code x-dead-letter-exchange}.
     *       Se uma mensagem desta fila for rejeitada, o RabbitMQ a envia para essa exchange
     *       (ver a seção "Dead Letter Queues" abaixo). As outras três filas seguem o mesmo padrão.</li>
     * </ul>
     *
     * <p>Atenção: os argumentos de uma fila não podem mudar depois que ela existe no RabbitMQ.
     * Se a fila já tiver sido criada sem a DLX, é preciso apagá-la (pelo painel do RabbitMQ)
     * para que ela seja recriada com a nova configuração.
     */
    @Bean
    public Queue criarFilaPropostaPendenteMsAnaliseCredito() {
        return QueueBuilder.durable("proposta-pendente.ms-analise-credito").deadLetterExchange("proposta-pendente-dlx.ex").build();
    }

    /** Fila de propostas pendentes consumida pelo microsserviço de notificação. */
    @Bean
    public Queue criarFilaPropostaPendenteMsNotificacao() {
        return QueueBuilder.durable("proposta-pendente.ms-notificacao").deadLetterExchange("proposta-pendente-dlx.ex").build();
    }

    /**
     * Fila de propostas já analisadas (concluídas), consumida por esta aplicação no
     * {@code PropostaConcluidaListener} para gravar o resultado da análise no banco.
     */
    @Bean
    public Queue criarFilaPropostaConcluidaMsProposta() {
        return QueueBuilder.durable("proposta-concluida.ms-proposta").deadLetterExchange("proposta-concluida-dlx.ex").build();
    }

    /** Fila de propostas concluídas consumida pelo microsserviço de notificação. */
    @Bean
    public Queue criarFilaPropostaConcluidaMsNotificacao() {
        return QueueBuilder.durable("proposta-concluida.ms-notificacao").deadLetterExchange("proposta-concluida-dlx.ex").build();
    }

    /**
     * Cria o {@link RabbitAdmin}, componente que declara no RabbitMQ as filas, exchanges e
     * bindings definidos como beans nesta classe.
     *
     * @param connectionFactory conexão com o RabbitMQ, criada automaticamente pelo Spring Boot
     *                          a partir das propriedades {@code spring.rabbitmq.*}
     */
    @Bean
    public RabbitAdmin criarRabbitAdmin(ConnectionFactory connectionFactory) {
        return new RabbitAdmin(connectionFactory);
    }

    /**
     * Força a criação das filas assim que a aplicação termina de subir.
     *
     * <p>Por padrão o {@code RabbitAdmin} só declara as filas na primeira vez que uma conexão
     * é aberta. Este listener "escuta" o evento {@link ApplicationReadyEvent} (aplicação pronta)
     * e chama {@code initialize()}, garantindo que as filas existam desde o início.
     * A expressão {@code event -> ...} é uma <i>lambda</i>: uma forma curta de implementar
     * uma interface que tem um único método.
     *
     * <p>Pode ser desligado com {@code rabbitmq.admin.inicializar-na-subida=false} (usado nos
     * testes, para que o build não dependa de um RabbitMQ rodando).
     */
    @Bean
    @ConditionalOnProperty(name = "rabbitmq.admin.inicializar-na-subida", havingValue = "true", matchIfMissing = true)
    public ApplicationListener<ApplicationReadyEvent> inicializarAdmin(RabbitAdmin rabbitAdmin) {
        return event -> rabbitAdmin.initialize();
    }

    /*
     * Dead Letter Queues (DLQ)
     *
     * Quando um consumidor rejeita uma mensagem (ex.: após esgotar as tentativas de retry),
     * o RabbitMQ não a descarta: ela é republicada na Dead Letter Exchange (DLX) configurada
     * na fila de origem via "x-dead-letter-exchange". A DLX (fanout) entrega a mensagem
     * na DLQ, onde fica guardada para análise ou reprocessamento manual.
     *
     *   proposta-pendente.ms-analise-credito ─┐
     *   proposta-pendente.ms-notificacao ─────┴─> proposta-pendente-dlx.ex ─> proposta-pendente.dlq
     *   proposta-concluida.ms-proposta ───────┐
     *   proposta-concluida.ms-notificacao ────┴─> proposta-concluida-dlx.ex ─> proposta-concluida.dlq
     *
     * O header "x-death" da mensagem informa de qual fila ela veio e o motivo da rejeição.
     *
     * Neste app, quem rejeita é o listener: o application.properties liga o retry
     * (3 tentativas) e desliga o "requeue", então após a 3ª falha a mensagem vai para a DLQ
     * em vez de voltar para a fila e ser reentregue para sempre.
     *
     * Para cada DLQ são necessários três beans: a fila, a exchange (DLX) e o binding entre elas.
     */

    /** DLQ que recebe as mensagens rejeitadas das filas de propostas pendentes. */
    @Bean
    public Queue criarFilaPropostaPendenteDlq(){
        return QueueBuilder.durable("proposta-pendente.dlq").build();
    }

    /**
     * Dead Letter Exchange das propostas pendentes. É uma exchange comum (fanout); ela só é
     * "de mensagens mortas" porque as filas de origem apontam para ela.
     */
    @Bean
    public FanoutExchange deadLetterExchangePendente() {
        return ExchangeBuilder.fanoutExchange("proposta-pendente-dlx.ex").build();
    }

    /**
     * Liga a DLQ de pendentes à sua DLX.
     *
     * <p>Chamar {@code criarFilaPropostaPendenteDlq()} aqui não cria uma segunda fila: em uma
     * classe {@code @Configuration}, o Spring intercepta chamadas entre métodos {@code @Bean}
     * e devolve o bean que já existe.
     */
    @Bean
    public Binding criarBindingPropostaPendente(){
        return BindingBuilder.bind(criarFilaPropostaPendenteDlq()).to(deadLetterExchangePendente());
    }

    /** DLQ que recebe as mensagens rejeitadas das filas de propostas concluídas. */
    @Bean
    public Queue criarFilaPropostaConcluidaDlq(){
        return QueueBuilder.durable("proposta-concluida.dlq").build();
    }

    /** Dead Letter Exchange das propostas concluídas. */
    @Bean
    public FanoutExchange deadLetterExchangeConcluida() {
        return ExchangeBuilder.fanoutExchange("proposta-concluida-dlx.ex").build();
    }

    /** Liga a DLQ de concluídas à sua DLX. */
    @Bean
    public Binding criarBindingPropostaConcluida(){
        return BindingBuilder.bind(criarFilaPropostaConcluidaDlq()).to(deadLetterExchangeConcluida());
    }


    /**
     * Cria a exchange do tipo <b>fanout</b> para propostas pendentes.
     *
     * <p>Uma exchange fanout é como um "megafone": entrega uma cópia de cada mensagem para
     * <b>todas</b> as filas ligadas a ela, ignorando a routing key. Assim, uma única publicação
     * chega tanto à análise de crédito quanto à notificação.
     */
    @Bean
    public FanoutExchange criarFanoutExchangePropostaPendente() {
        return ExchangeBuilder.fanoutExchange(exchagePropostaPendente).build();
    }

    /**
     * Exchange fanout de propostas concluídas. Quem publica nela é o microsserviço de
     * análise de crédito; esta aplicação só a declara (junto com as filas e bindings)
     * para garantir que a estrutura exista independentemente de qual serviço suba primeiro.
     */
    @Bean
    public FanoutExchange criarFanoutExchangePropostaConcluida() {
        return ExchangeBuilder.fanoutExchange(exchagePropostaConcluida).build();
    }

    /** Liga a fila da análise de crédito à exchange de propostas pendentes. */
    @Bean
    public Binding criarBindingPropostaPendenteMsAnaliseCredito(){
        return BindingBuilder.bind(criarFilaPropostaPendenteMsAnaliseCredito()).to(criarFanoutExchangePropostaPendente());
    }

    /** Liga a fila de notificação à exchange de propostas pendentes. */
    @Bean
    public Binding criarBindingPropostaPendenteMsNotificacao(){
        return BindingBuilder.bind(criarFilaPropostaPendenteMsNotificacao()).to(criarFanoutExchangePropostaPendente());
    }

    /** Liga a fila deste app à exchange de propostas concluídas. */
    @Bean
    public Binding criarBindingPropostaConcluidaMsPropostaApp(){
        return BindingBuilder.bind(criarFilaPropostaConcluidaMsProposta()).to(criarFanoutExchangePropostaConcluida());
    }

    /** Liga a fila de notificação à exchange de propostas concluídas. */
    @Bean
    public Binding criarBindingPropostaConcluidaMsNotificacao(){
        return BindingBuilder.bind(criarFilaPropostaConcluidaMsNotificacao()).to(criarFanoutExchangePropostaConcluida());
    }

    /**
     * Conversor que transforma objetos Java em JSON (e vice-versa) usando a biblioteca Jackson.
     * Sem ele, o RabbitMQ receberia o objeto serializado no formato binário do Java,
     * que outros sistemas (em outras linguagens) não conseguiriam ler.
     *
     * <p>Ele vale nos dois sentidos: o {@link RabbitTemplate} abaixo o usa para <b>enviar</b>,
     * e o Spring Boot, ao encontrar este bean, o aplica também aos {@code @RabbitListener}
     * para <b>receber</b> (é assim que o JSON vira um objeto {@code Proposta} no listener).
     */
    @Bean
    public JacksonJsonMessageConverter jacksonJsonMessageConverter() {
        return new JacksonJsonMessageConverter();
    }

    /**
     * Cria o {@link RabbitTemplate}, a classe usada para <b>enviar</b> mensagens ao RabbitMQ
     * (parecido com o que o {@code JdbcTemplate} faz para o banco de dados).
     *
     * @param connectionFactory conexão com o RabbitMQ
     * @param messageConverter  conversor para JSON definido acima
     * @return template configurado para enviar mensagens em JSON
     */
    @Bean
    public RabbitTemplate criarRabbitTemplate(ConnectionFactory connectionFactory,
                                              JacksonJsonMessageConverter messageConverter) {
        RabbitTemplate rabbitTemplate = new RabbitTemplate(connectionFactory);
        rabbitTemplate.setMessageConverter(messageConverter);
        // "mandatory": mensagens que não chegam a nenhuma fila são devolvidas pelo broker
        // (publisher returns) em vez de descartadas. O NotificacaoRabbitService verifica isso.
        rabbitTemplate.setMandatory(true);
        return rabbitTemplate;
    }

}
