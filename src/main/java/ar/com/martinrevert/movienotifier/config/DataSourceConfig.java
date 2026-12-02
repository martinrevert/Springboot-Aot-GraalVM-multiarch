package ar.com.martinrevert.movienotifier.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import javax.sql.DataSource;
import java.util.Properties;

@Configuration
@EnableConfigurationProperties(DataSourceConfig.DataSourceProperties.class)
public class DataSourceConfig {

    private static final Logger logger = LoggerFactory.getLogger(DataSourceConfig.class);
    private static final String MARIADB_DRIVER = "org.mariadb.jdbc.Driver";

    /**
     * Builds the primary datasource using configured datasource and Hikari pool properties.
     *
     * @param props bound datasource properties
     * @return configured Hikari datasource
     */
    @Bean
    @Primary
    public DataSource dataSource(DataSourceProperties props) {
        if (props.getUrl() == null || props.getUrl().isBlank()) {
            throw new IllegalStateException(
                "Database URL is not configured. Set SPRING_DATASOURCE_URL (spring.datasource.url)."
            );
        }

        HikariProperties hikari = props.getHikari();
        logger.info("Initializing DataSource: driver={} maxPoolSize={} minIdle={}",
            props.getDriverClassName(), hikari.getMaximumPoolSize(), hikari.getMinimumIdle());

        HikariConfig config = new HikariConfig();
        config.setPoolName(hikari.getPoolName());
        config.setMaximumPoolSize(hikari.getMaximumPoolSize());
        config.setMinimumIdle(hikari.getMinimumIdle());
        config.setConnectionTimeout(hikari.getConnectionTimeout());
        config.setIdleTimeout(hikari.getIdleTimeout());
        config.setMaxLifetime(hikari.getMaxLifetime());

        String driverClass = props.getDriverClassName();
        boolean useMariaDbDataSource = driverClass == null || driverClass.isBlank() || MARIADB_DRIVER.equals(driverClass);

        if (useMariaDbDataSource) {
            config.setDataSourceClassName("org.mariadb.jdbc.MariaDbDataSource");
            Properties dataSourceProps = new Properties();
            if (props.getUrl() != null) {
                dataSourceProps.setProperty("url", props.getUrl());
            }
            if (props.getUsername() != null) {
                dataSourceProps.setProperty("user", props.getUsername());
            }
            if (props.getPassword() != null) {
                dataSourceProps.setProperty("password", props.getPassword());
            }
            config.setDataSourceProperties(dataSourceProps);
        } else {
            config.setDriverClassName(driverClass);
            config.setJdbcUrl(props.getUrl());
            config.setUsername(props.getUsername());
            config.setPassword(props.getPassword());
        }

        return new HikariDataSource(config);
    }

    @ConfigurationProperties(prefix = "spring.datasource")
    public static class DataSourceProperties {
        private String url;
        private String username;
        private String password;
        private String driverClassName;
        private HikariProperties hikari = new HikariProperties();

        public String getUrl() { return url; }
        public void setUrl(String url) { this.url = url; }

        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }

        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }

        public String getDriverClassName() { return driverClassName; }
        public void setDriverClassName(String driverClassName) { this.driverClassName = driverClassName; }

        public HikariProperties getHikari() { return hikari; }
        public void setHikari(HikariProperties hikari) { this.hikari = hikari; }
    }

    public static class HikariProperties {
        private String poolName = "movie-notifier-pool";
        private int maximumPoolSize = 3;
        private int minimumIdle = 1;
        private long connectionTimeout = 10_000L;
        private long idleTimeout = 300_000L;
        private long maxLifetime = 1_800_000L;

        public String getPoolName() { return poolName; }
        public void setPoolName(String poolName) { this.poolName = poolName; }

        public int getMaximumPoolSize() { return maximumPoolSize; }
        public void setMaximumPoolSize(int maximumPoolSize) { this.maximumPoolSize = maximumPoolSize; }

        public int getMinimumIdle() { return minimumIdle; }
        public void setMinimumIdle(int minimumIdle) { this.minimumIdle = minimumIdle; }

        public long getConnectionTimeout() { return connectionTimeout; }
        public void setConnectionTimeout(long connectionTimeout) { this.connectionTimeout = connectionTimeout; }

        public long getIdleTimeout() { return idleTimeout; }
        public void setIdleTimeout(long idleTimeout) { this.idleTimeout = idleTimeout; }

        public long getMaxLifetime() { return maxLifetime; }
        public void setMaxLifetime(long maxLifetime) { this.maxLifetime = maxLifetime; }
    }
}
