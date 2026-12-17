package com.usn.labhub.user.hardware;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HardwareStateMachineTest {

    @Test
    void productOnlyAllowsActiveToArchived() {
        assertDoesNotThrow(() ->
                HardwareStateMachine.requireProductTransition("ACTIVE", "ARCHIVED"));
        assertThrows(IllegalArgumentException.class, () ->
                HardwareStateMachine.requireProductTransition("ARCHIVED", "ACTIVE"));
        assertThrows(IllegalArgumentException.class, () ->
                HardwareStateMachine.requireProductTransition("ACTIVE", "ACTIVE"));
    }

    @Test
    void versionOnlyAllowsDraftToPublishedToDeprecated() {
        assertDoesNotThrow(() ->
                HardwareStateMachine.requireVersionTransition("DRAFT", "PUBLISHED"));
        assertDoesNotThrow(() ->
                HardwareStateMachine.requireVersionTransition("PUBLISHED", "DEPRECATED"));
        assertThrows(IllegalArgumentException.class, () ->
                HardwareStateMachine.requireVersionTransition("DRAFT", "DEPRECATED"));
        assertThrows(IllegalArgumentException.class, () ->
                HardwareStateMachine.requireVersionTransition("DEPRECATED", "PUBLISHED"));
        assertThrows(IllegalArgumentException.class, () ->
                HardwareStateMachine.requireVersionTransition("PUBLISHED", "DRAFT"));
    }
}
