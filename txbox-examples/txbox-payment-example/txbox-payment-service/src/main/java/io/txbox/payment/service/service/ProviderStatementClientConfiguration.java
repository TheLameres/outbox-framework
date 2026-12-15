package io.txbox.payment.service.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

@Configuration
public class ProviderStatementClientConfiguration {

    @Bean
    public ProviderStatementClient providerStatementClient(
            @Value("${payment.provider.statement-url}") String statementUrl) {
        var restClient = RestClient.builder().baseUrl(statementUrl).build();
        var proxyFactory = HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build();
        return proxyFactory.createClient(ProviderStatementClient.class);
    }
}
