package com.example.homework.notification.channel;

import com.example.homework.notification.config.DispatchProperties;
import com.example.homework.notification.config.DispatchProperties.ChannelSettings;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.*;

@Component
@EnableConfigurationProperties(DispatchProperties.class)
public class ChannelRegistry {
    private final Map<String, RegisteredChannel> channels;

    public ChannelRegistry(DispatchProperties properties, Map<String, ChannelFactory> factories) {
        Set<String> names = new HashSet<>();
        Map<String, RegisteredChannel> registered = new HashMap<>();
        properties.channels().forEach((key, settings) -> {
            String name = normalize(key);
            validateName(name, names);
            if (settings.enabled()) {
                registered.put(name, createChannel(name, settings, factories));
            }
        });
        channels = Map.copyOf(registered);
    }

    public Optional<RegisteredChannel> find(String name) {
        return Optional.ofNullable(channels.get(normalize(name)));
    }

    private static RegisteredChannel createChannel(
            String name, ChannelSettings settings, Map<String, ChannelFactory> factories
    ) {
        ChannelFactory factory = settings.provider() == null ? null : factories.get(settings.provider());
        if (factory == null) {
            throw new IllegalArgumentException("Missing provider for channel " + name);
        }
        return new RegisteredChannel(name, factory.create(settings), settings.circuitBreaker(),
                settings.targetFailureThreshold());
    }

    private static void validateName(String name, Set<String> names) {
        if (name.isBlank() || name.length() > 32 || !names.add(name)) {
            throw new IllegalArgumentException("Invalid or duplicate channel name: " + name);
        }
    }

    private static String normalize(String name) {
        return name.trim().toUpperCase(Locale.ROOT);
    }
}
