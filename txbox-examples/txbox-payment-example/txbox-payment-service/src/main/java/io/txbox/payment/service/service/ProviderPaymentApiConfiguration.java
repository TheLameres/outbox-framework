package io.txbox.payment.service.service;

import com.somecompany.payment.contract.ProviderPaymentApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.support.RestClientHttpServiceGroupConfigurer;
import org.springframework.web.service.registry.ImportHttpServices;

@Configuration
@ImportHttpServices(group = "payment-provider", types = ProviderPaymentApi.class)
public class ProviderPaymentApiConfiguration {

    @Bean
    public RestClientHttpServiceGroupConfigurer providerPaymentApiConfigurer(
            @Value("${payment.provider.base-url}") String baseUrl) {
        return groups -> groups.filterByName("payment-provider")
                .forEachClient((group, clientBuilder) -> clientBuilder.baseUrl(baseUrl));
    }
}
