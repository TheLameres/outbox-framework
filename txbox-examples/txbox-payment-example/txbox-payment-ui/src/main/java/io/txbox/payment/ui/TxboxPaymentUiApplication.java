package io.txbox.payment.ui;

import com.somecompany.payment.contract.ProviderPaymentApi;
import io.txbox.payment.api.AccountApi;
import io.txbox.payment.api.PaymentApi;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.service.registry.ImportHttpServices;

@SpringBootApplication
@ImportHttpServices(group = "payment", types = {PaymentApi.class, AccountApi.class})
@ImportHttpServices(group = "provider", types = ProviderPaymentApi.class)
public class TxboxPaymentUiApplication {

    public static void main(String[] args) {
        SpringApplication.run(TxboxPaymentUiApplication.class, args);
    }

}
