package com.usn.labhub.user.asset;

import com.usn.labhub.user.UsnHubApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest(
        classes = UsnHubApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.profiles.active=test",
                "spring.datasource.url=${USNHUB_TEST_MYSQL_URL:jdbc:h2:mem:w48-asset-fault;MODE=MySQL;DB_CLOSE_DELAY=-1}",
                "spring.datasource.username=${USNHUB_TEST_MYSQL_USERNAME:sa}",
                "spring.datasource.password=${USNHUB_TEST_MYSQL_PASSWORD:}",
                "spring.flyway.enabled=true",
                "usnhub.iot.mqtt.enabled=false",
                "usnhub.iot.operations.timeout-enabled=false",
                "usnhub.inventory.issue.expiry-delay-ms=3600000",
                "usnhub.asset.test-fault-point=AFTER_MAINTENANCE_CREATED"
        }
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
@TestPropertySource(properties = "usnhub.asset.test-fault-point=AFTER_MAINTENANCE_CREATED")
class AssetLoanFaultRollbackIntegrationTest extends AssetApiIntegrationTest {
    @Override
    void damagedReturnCreatesMaintenanceAndMovesAssetToMaintenance() {
    }

    @Test
    void rollsBackDamagedReturnAtControlledFailurePoint() {
        verifyDamagedReturnRollbackAtControlledFailurePoint();
    }
}
