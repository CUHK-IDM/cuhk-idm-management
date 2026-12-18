package com.shimi.gogoscrum.testing.model;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TestEvidenceTest {
    @Test
    void readingDetailsDoesNotUnlinkEvidence() {
        TestCase test = new TestCase(42L);
        TestRun attempt = new TestRun();
        test.setLatestRun(attempt);
        attempt.setTestCase(test);
        TestPlanItem item = new TestPlanItem();
        item.setTestCase(test);
        item.setLatestRun(attempt);
        assertNotNull(test.toDto().getLatestRun());
        assertNotNull(attempt.toDto().getTestCase());
        assertNotNull(item.toDto().getLatestRun());
        assertSame(test, attempt.getTestCase());
        assertSame(attempt, test.getLatestRun());
    }
}
