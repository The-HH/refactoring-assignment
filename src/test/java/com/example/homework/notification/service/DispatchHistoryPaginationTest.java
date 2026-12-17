package com.example.homework.notification.service;

import com.example.homework.notification.channel.ChannelRegistry;
import com.example.homework.notification.config.DispatchProperties;
import com.example.homework.notification.domain.Dispatch;
import com.example.homework.notification.domain.DispatchStatus;
import com.example.homework.notification.persistence.DispatchPersistence;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DispatchHistoryPaginationTest {

    @Test
    void forwardsLimitAndExclusiveCursorToPersistence() {
        DispatchPersistence persistence = mock(DispatchPersistence.class);
        DispatchService service = new DispatchService(
                persistence, mock(ChannelRegistry.class), mock(DispatchAttemptService.class),
                mock(DispatchProperties.class));
        Dispatch expected = new Dispatch(12, "SMS", "recipient", "payload", DispatchStatus.SENT,
                null, Instant.EPOCH, Instant.EPOCH);
        when(persistence.findRecentDispatches(5, 12L)).thenReturn(List.of(expected));

        List<Dispatch> page = service.findRecentDispatches(5, 12L);

        assertThat(page).containsExactly(expected);
        verify(persistence).findRecentDispatches(5, 12L);
    }
}
