package io.txbox.consumer.configuration;

import java.util.List;

public interface InboxConfiguration {
    List<String> domainEventBasePackages();
}
