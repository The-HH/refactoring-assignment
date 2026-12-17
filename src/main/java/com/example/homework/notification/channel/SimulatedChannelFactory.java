package com.example.homework.notification.channel;

import com.example.homework.notification.config.DispatchProperties.ChannelSettings;
import com.example.homework.notification.domain.DeliveryResult;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component("simulated")
//@Profile("!prod & (local | test)")
public class SimulatedChannelFactory implements ChannelFactory {
    @Override
    public NotificationChannel create(ChannelSettings settings) {
        DeliveryResult result = settings.result();
        if (result == null) {
            throw new IllegalArgumentException("Simulated channel requires a result");
        }
        return (target, payload) -> result;
    }
}
