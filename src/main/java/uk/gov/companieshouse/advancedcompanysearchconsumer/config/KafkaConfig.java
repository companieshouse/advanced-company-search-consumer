package uk.gov.companieshouse.advancedcompanysearchconsumer.config;

import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.kafka.autoconfigure.KafkaConfigBuilder;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties.Listener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import uk.gov.companieshouse.advancedcompanysearchconsumer.serialization.ResourceChangedDataDeserializer;
import uk.gov.companieshouse.advancedcompanysearchconsumer.serialization.ResourceChangedDataSerializer;
import uk.gov.companieshouse.advancedcompanysearchconsumer.service.RetryableTopicErrorInterceptor;
import uk.gov.companieshouse.logging.Logger;
import uk.gov.companieshouse.stream.ResourceChangedData;

@Configuration
@EnableKafka
public class KafkaConfig {

    private final ResourceChangedDataDeserializer deserializer;
    private final ResourceChangedDataSerializer serializer;
    private final KafkaProperties properties;
    private final Logger logger;
    private final boolean isKafkaAuthenticationEnabled;

    /**
     * Kafka Consumer Factory Message.
     */
    public KafkaConfig(final ResourceChangedDataDeserializer deserializer,
            final ResourceChangedDataSerializer serializer,
            final KafkaProperties properties,
            final Logger logger,
            @Value("${spring.application.kafka-authentication-enabled}") boolean isKafkaAuthenticationEnabled) {
        this.deserializer = deserializer;
        this.serializer = serializer;
        this.properties = properties;
        this.logger = logger;
        this.isKafkaAuthenticationEnabled = isKafkaAuthenticationEnabled;
    }

    private Map<String, Object> consumerConfigs() {
        logger.info("consumerConfigs(bootstrapServers=%s) method called.".formatted(properties.getBootstrapServers()));

        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, properties.getBootstrapServers());
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        props.put(ErrorHandlingDeserializer.KEY_DESERIALIZER_CLASS, StringDeserializer.class);
        props.put(ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS, ResourceChangedDataDeserializer.class);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
        props.put(ConsumerConfig.ISOLATION_LEVEL_CONFIG, "read_committed");

        // Add the kafka consumer properties for the Kafka v4.x authentication and encryption configuration
        if (isKafkaAuthenticationEnabled) {
            logger.info("Kafka authentication enabled, adding consumer properties for Kafka v4.x authentication!");
            props.putAll(KafkaConfigBuilder.of(properties).consumer().build());
        }

        return props;
    }

    @Bean
    public ConsumerFactory<@NonNull String, ResourceChangedData> consumerFactory() {
        logger.info("consumerFactory() method called.");

        Map<String, Object> configuration = consumerConfigs();

        return new DefaultKafkaConsumerFactory<>(configuration, new StringDeserializer(),
                new ErrorHandlingDeserializer<>(deserializer));
    }

    @Bean
    @SuppressWarnings("java:S4449") // Nullness of parameters should be guaranteed (for concurrency)
    public ConcurrentKafkaListenerContainerFactory<@NonNull String, @NonNull ResourceChangedData> listenerContainerFactory() {
        logger.info("listenerContainerFactory() method called.");

        // We need to get the concurrency value from the properties, but we can't do that until after the bean
        // has been created, so we need to create the factory first and then set the concurrency value.
        Listener listener = properties.getListener();

        var factory = new ConcurrentKafkaListenerContainerFactory<@NonNull String, @NonNull ResourceChangedData>();
        factory.setConsumerFactory(consumerFactory());
        factory.setConcurrency(listener.getConcurrency() == null ? 1 : listener.getConcurrency());
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);

        return factory;
    }

    @Bean
    public ProducerFactory<@NonNull String, Object> producerFactory() {
        logger.info("producerFactory() method called.");

        Map<String, Object> props = new HashMap<>();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, properties.getBootstrapServers());
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ResourceChangedDataSerializer.class);
        props.put(ProducerConfig.INTERCEPTOR_CLASSES_CONFIG, RetryableTopicErrorInterceptor.class.getName());

        // Add the kafka producer properties for the Kafka v4.x authentication and encryption configuration
        if (isKafkaAuthenticationEnabled) {
            logger.info("Kafka authentication enabled, adding producer properties for Kafka v4.x authentication!");
            props.putAll(KafkaConfigBuilder.of(properties).producer().build());
        }

        return new DefaultKafkaProducerFactory<>(props, new StringSerializer(), serializer);
    }

    @Bean
    public KafkaTemplate<@NonNull String, @NonNull Object> kafkaTemplate(final ProducerFactory<@NonNull String, Object> producerFactory) {
        logger.info("kafkaTemplate(listeners=%d) method called.".formatted(producerFactory.getListeners().size()));

        return new KafkaTemplate<>(producerFactory);
    }


}