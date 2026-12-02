package ar.com.martinrevert.movienotifier.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DataSourceConfigTest {

    @Test
    void dataSourceFailsFastWhenUrlIsMissingOrBlank() {
        DataSourceConfig config = new DataSourceConfig();

        DataSourceConfig.DataSourceProperties nullUrlProps = new DataSourceConfig.DataSourceProperties();
        IllegalStateException nullEx = assertThrows(IllegalStateException.class, () -> config.dataSource(nullUrlProps));
        assertTrue(nullEx.getMessage().contains("SPRING_DATASOURCE_URL"));

        DataSourceConfig.DataSourceProperties blankUrlProps = new DataSourceConfig.DataSourceProperties();
        blankUrlProps.setUrl("   ");
        IllegalStateException blankEx = assertThrows(IllegalStateException.class, () -> config.dataSource(blankUrlProps));
        assertTrue(blankEx.getMessage().contains("SPRING_DATASOURCE_URL"));
    }
}
