package com.aisupport.ticket.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.aisupport.common.enums.TicketStatus;

class TicketStateTransitionTest {

    @Test
    void transitionTo_fromAnalyzingToAssigned_shouldSucceedForPartialOrchestration() {
        Ticket ticket = Ticket.builder()
                .ticketNumber("TKT-1")
                .customerEmail("user@example.com")
                .subject("Help")
                .message("Details")
                .status(TicketStatus.ANALYZING)
                .build();

        ticket.transitionTo(TicketStatus.ASSIGNED);

        assertThat(ticket.getStatus()).isEqualTo(TicketStatus.ASSIGNED);
    }

    @Test
    void transitionTo_fromClosedToAssigned_shouldThrowIllegalState() {
        Ticket ticket = Ticket.builder()
                .ticketNumber("TKT-2")
                .customerEmail("user@example.com")
                .subject("Help")
                .message("Details")
                .status(TicketStatus.CLOSED)
                .build();

        assertThatThrownBy(() -> ticket.transitionTo(TicketStatus.ASSIGNED))
                .isInstanceOf(IllegalStateException.class);
    }
}
