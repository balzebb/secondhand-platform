package cn.campus.secondhand;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.boot.autoconfigure.flyway.FlywayProperties;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.flywaydb.core.api.MigrationVersion;

@Configuration
public class SchemaStartupGuard {
    @Bean FlywayMigrationStrategy verifiedMigrationStrategy() {
        return flyway -> {
            int target=migrationTarget(flyway.getConfiguration().getTarget());
            flyway.migrate();
            try(var connection=flyway.getConfiguration().getDataSource().getConnection()){
                connection.setReadOnly(true);
                verify(connection,true);
                SchemaVersionVerifier.verifyEntries(SchemaVersionVerifier.readEntries(connection),target);
                var verifier=new SchemaAdoptionVerifier();
                try{verifier.verifyMigrated(connection,SchemaAdoptionVerifier.Profile.CURRENT,target);}
                catch(SQLException currentFailure){
                    try{verifier.verifyMigrated(connection,SchemaAdoptionVerifier.Profile.LEGACY,target);}
                    catch(SQLException legacyFailure){currentFailure.addSuppressed(legacyFailure);throw currentFailure;}
                }
            }catch(Exception failure){throw new IllegalStateException("Post-migration schema guard refused before business initialization: "+failure.getMessage(),failure);}
        };
    }
    static int migrationTarget(MigrationVersion version){
        if(version==null||version.equals(MigrationVersion.LATEST))return 6;
        for(int target=1;target<=6;target++)if(version.equals(MigrationVersion.fromVersion(Integer.toString(target))))return target;
        throw new IllegalStateException("UNSUPPORTED_MIGRATION_TARGET: supported targets are 1, 2, 3, 4, 5, 6 and latest");
    }
    @Bean static BeanFactoryPostProcessor schemaStartupCheck(Environment environment) {
        return factory -> {
            var options=bindOptions(environment);
            validateConfiguration(options.isEnabled(),options.isValidateOnMigrate(),options.isBaselineOnMigrate(),options.isCleanDisabled());
            DatabaseInstanceScope.current().requireUrl(environment.getRequiredProperty("spring.datasource.url"));
            try(var connection=DriverManager.getConnection(environment.getRequiredProperty("spring.datasource.url"),environment.getRequiredProperty("spring.datasource.username"),environment.getRequiredProperty("spring.datasource.password"))){
                connection.setReadOnly(true);
                verify(connection,options.isEnabled());
            }catch(Exception failure){throw new IllegalStateException("Database startup guard refused before business initialization: "+failure.getMessage(),failure);}
        };
    }
    static FlywayProperties bindOptions(Environment environment){return Binder.get(environment).bind("spring.flyway",Bindable.of(FlywayProperties.class)).orElseGet(FlywayProperties::new);}
    static void validateConfiguration(boolean enabled,boolean validate,boolean automaticBaseline,boolean cleanDisabled){
        if(enabled&&(!validate||automaticBaseline||!cleanDisabled))throw new IllegalStateException("UNSAFE_MIGRATION_CONFIGURATION: require checksum validation, explicit baseline and disabled clean");
    }
    static void verify(Connection connection,boolean migrationsEnabled) throws Exception {
        DatabaseInstanceScope.current().verify(connection);
        boolean history=scalar(connection,"SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='flyway_schema_history'").equals("1");
        long rows=0,failed=0;
        if(history){
            rows=Long.parseLong(scalar(connection,"SELECT COUNT(*) FROM flyway_schema_history"));
            failed=Long.parseLong(scalar(connection,"SELECT COUNT(*) FROM flyway_schema_history WHERE success=0"));
        }
        validateHistory(migrationsEnabled,history,rows,failed);
        if(history&&migrationsEnabled){validateAdoptionProgress(
            Long.parseLong(scalar(connection,"SELECT COUNT(*) FROM flyway_schema_history WHERE type='BASELINE'")),
            Long.parseLong(scalar(connection,"SELECT COUNT(*) FROM flyway_schema_history WHERE type='BASELINE' AND version REGEXP '^0+$' AND success=1")),
            Long.parseLong(scalar(connection,"SELECT COUNT(*) FROM flyway_schema_history WHERE version REGEXP '^0*[0-6]$' AND success=1")));
            var entries=SchemaVersionVerifier.readEntries(connection);
            int versions=entries.size()-("BASELINE".equals(entries.get(0).type())?1:0);
            SchemaVersionVerifier.verifyEntries(entries,versions);
        }
        if(!history&&!migrationsEnabled)new SchemaAdoptionVerifier().verifyRuntime(connection);
    }
    static void validateAdoptionProgress(long baselines,long zeroBaselines,long completedVersions){
        if(baselines>0&&(baselines!=1||zeroBaselines!=1||(completedVersions<4||completedVersions>7)))throw new IllegalStateException("RECOVERY_REQUIRED: explicit adoption baseline exists without all required successful versions");
    }
    static void validateHistory(boolean enabled,boolean exists,long rows,long failed) {
        if(!exists)return;
        if(!enabled)throw new IllegalStateException("MIGRATION_REQUIRED: version history exists but Flyway is disabled; do not bypass validation");
        if(rows<=0||failed!=0)throw new IllegalStateException("RECOVERY_REQUIRED: empty or failed migration history; inspect recovery evidence rather than repairing automatically");
    }
    private static String scalar(Connection connection,String sql) throws SQLException {
        try(var statement=connection.createStatement();var rows=statement.executeQuery(sql)){if(!rows.next())throw new SQLException("Missing startup metadata");return rows.getString(1);}
    }
}
