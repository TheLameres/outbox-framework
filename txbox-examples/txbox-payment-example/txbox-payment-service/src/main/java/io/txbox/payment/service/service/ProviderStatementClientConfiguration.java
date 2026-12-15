package io.txbox.payment.service.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.support.RestClientHttpServiceGroupConfigurer;
import org.springframework.web.service.registry.ImportHttpServices;

@Configuration
@ImportHttpServices(group = "payment-provider", types = ProviderStatementClient.class)
public class ProviderStatementClientConfiguration {

    @Bean
    public RestClientHttpServiceGroupConfigurer providerStatementClientConfigurer(
            @Value("${payment.provider.statement-url}") String statementUrl) {
        return groups -> groups.filterByName("payment-provider")
                .forEachClient((group, clientBuilder) -> clientBuilder.baseUrl(statementUrl));
    }
}
