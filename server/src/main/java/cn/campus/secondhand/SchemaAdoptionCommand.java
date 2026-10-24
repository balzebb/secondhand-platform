package cn.campus.secondhand;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;

final class SchemaAdoptionCommand {
    private static final Path PROJECT=Path.of("E:/软件工程开发/secondhand-platform");
    private static final String LOCK="campus-secondhand-maintenance-v1";
    static void requireRequest(String[] args,String username,int port) {
        if(args.length!=4||!("--adopt-schema".equals(args[0])||"--adopt-isolated-schema".equals(args[0])))throw new IllegalArgumentException("Usage: --adopt-schema|--adopt-isolated-schema CURRENT|LEGACY database manifest.json");
        SchemaAdoptionVerifier.Profile.valueOf(args[1].toUpperCase(Locale.ROOT));
        if(!args[2].matches("campus_secondhand(?:_native_test|_schema_[0-9a-f]{12})?"))throw new IllegalArgumentException("Refuse unrelated database name");
        if(!"root".equals(username))throw new IllegalArgumentException("Explicit adoption requires maintenance root, not application credentials");
        boolean isolated="--adopt-isolated-schema".equals(args[0]);
        if((isolated&&port!=3308)||(!isolated&&port!=3307))throw new IllegalArgumentException("Adoption command does not match the explicitly selected instance scope");
    }
    static void run(String[] args) throws Exception {
        var scope=DatabaseInstanceScope.current();
        String username=System.getenv().getOrDefault("SECONDHAND_DB_USER","secondhand_app");
        requireRequest(args,username,scope.port());
        var profile=SchemaAdoptionVerifier.Profile.valueOf(args[1].toUpperCase(Locale.ROOT));
        String schema=args[2];
        if(!schema.matches("campus_secondhand(?:_native_test|_schema_[0-9a-f]{12})?"))throw new IllegalArgumentException("Refuse unrelated database name");
        String password=java.util.Objects.requireNonNull(System.getenv("SECONDHAND_DB_PASSWORD"),"SECONDHAND_DB_PASSWORD is required");
        String url=scope.jdbcUrl(schema);
        if(scope.port()==3307)requireStopped(48080);requireStopped(48082);
        try(var connection=DriverManager.getConnection(url,username,password)){
            scope.verify(connection);
            if(!scalar(connection,"SELECT GET_LOCK('"+LOCK+"',0)").equals("1"))throw new SQLException("Another project maintenance command owns the lease");
            boolean offlineOwned=false,mutationStarted=false,complete=false;
            Path journal=null;
            try{
                if(!scalar(connection,"SELECT @@offline_mode").equals("0"))throw new SQLException("MySQL is already offline; do not overwrite another maintenance/recovery state");
                requireNoClients(connection);
                if(!scalar(connection,"SELECT (SELECT COUNT(*) FROM mysql.user WHERE User='secondhand_app' AND Super_priv='Y')+(SELECT COUNT(*) FROM mysql.global_grants WHERE USER='secondhand_app' AND PRIV='CONNECTION_ADMIN')+(SELECT COUNT(*) FROM mysql.role_edges WHERE TO_USER='secondhand_app')").equals("0"))throw new SQLException("Application account can bypass offline mode; review global privileges/roles before adoption");
                new SchemaAdoptionVerifier().verify(connection,profile);
                execute(connection,"SET GLOBAL offline_mode=ON");offlineOwned=true;
                requireNoClients(connection);
                journal=createJournal(schema,profile,args[3],scope);
                System.out.println("MAINTENANCE_OFFLINE: ordinary application connections blocked; privileged DB administrators remain a trusted boundary");
                verifyBackup(schema,args[3],password,scope);
                if(scope.port()==3307)requireStopped(48080);requireStopped(48082);
                new SchemaAdoptionVerifier().verify(connection,profile);
                var flyway=Flyway.configure().dataSource(url,username,password).locations("classpath:db/migration")
                    .baselineVersion("0").baselineDescription("Explicit verified legacy adoption")
                    .baselineOnMigrate(false).cleanDisabled(true).validateOnMigrate(true).target("3").load();
                updateJournal(journal,"MIGRATING");mutationStarted=true;
                flyway.baseline();flyway.migrate();flyway.validate();
                if(!Arrays.stream(flyway.info().applied()).map(info->info.getVersion()).toList().equals(List.of(MigrationVersion.fromVersion("0"),MigrationVersion.fromVersion("1"),MigrationVersion.fromVersion("2"),MigrationVersion.fromVersion("3"))))throw new SQLException("Unexpected adoption migration version set");
                if(!scalar(connection,"SELECT COUNT(*) FROM flyway_schema_history WHERE success=1").equals("4"))throw new SQLException("Adoption history contains unsuccessful migrations");
                new SchemaAdoptionVerifier().verifyMigrated(connection,profile);
                updateJournal(journal,"COMPLETE");complete=true;
                System.out.println("PASS explicit schema adoption: baseline 0 and V001/V002/V003 validated; no business beans/seeds started");
            }catch(Exception failure){
                if(journal!=null)updateJournal(journal,mutationStarted?"RECOVERY_REQUIRED":"PRECHECK_FAILED");
                throw failure;
            }finally{
                try{
                    if(offlineOwned&&(!mutationStarted||complete))execute(connection,"SET GLOBAL offline_mode=OFF");
                    else if(offlineOwned)System.err.println("RECOVERY_REQUIRED: migration may have changed nontransactional DDL; MySQL remains offline. Do not blindly repair or resume business services.");
                }finally{execute(connection,"DO RELEASE_LOCK('"+LOCK+"')");}
            }
        }
    }
    private static void requireStopped(int port) throws Exception {
        try(var socket=new Socket()){
            try{socket.connect(new InetSocketAddress("127.0.0.1",port),1000);}
            catch(ConnectException refused){return;}
            throw new IllegalStateException("Project backend port "+port+" is still running; stop it before instance maintenance");
        }
    }
    private static void requireNoClients(Connection connection) throws SQLException {
        if(!scalar(connection,"SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE ID<>CONNECTION_ID() AND COMMAND<>'Daemon'").equals("0"))throw new SQLException("Other project MySQL clients are active; close them rather than killing unowned connections");
    }
    private static void verifyBackup(String schema,String manifest,String password,DatabaseInstanceScope scope) throws Exception {
        var arguments=new java.util.ArrayList<>(List.of("C:/Windows/System32/WindowsPowerShell/v1.0/powershell.exe","-NoProfile","-ExecutionPolicy","Bypass","-File",PROJECT.resolve("校验接管备份.ps1").toString(),"-Schema",schema,"-ManifestPath",manifest));
        if(scope.port()==3308){arguments.addAll(List.of("-FixtureId",System.getenv("SECONDHAND_INSTANCE_FIXTURE"),"-Staged"));}
        var builder=new ProcessBuilder(arguments).inheritIO();
        builder.environment().put("SECONDHAND_MYSQL_ROOT_PASSWORD",password);
        builder.environment().put("PSModulePath","C:/Windows/System32/WindowsPowerShell/v1.0/Modules;C:/Program Files/WindowsPowerShell/Modules");
        var process=builder.start();
        if(process.waitFor()!=0)throw new IllegalStateException("Verified joint backup gate refused; no baseline or migration executed");
    }
    private static Path createJournal(String schema,SchemaAdoptionVerifier.Profile profile,String manifest,DatabaseInstanceScope scope) throws Exception {
        Path data=(scope.port()==3308?Path.of(scope.dataDirectory()).getParent():PROJECT.resolve("data")).toAbsolutePath().normalize();
        if(!data.toRealPath().equals(data))throw new IllegalStateException("Refuse redirected project data directory");
        Path directory=data.resolve("maintenance");
        if(Files.exists(directory)){if(!directory.toRealPath().equals(directory))throw new IllegalStateException("Refuse redirected maintenance directory");}
        else Files.createDirectory(directory);
        Path journal=directory.resolve("adoption-"+UUID.randomUUID()+".json");
        var values=new LinkedHashMap<String,Object>();values.put("sourceSchema",schema);values.put("profile",profile.name());values.put("manifest",manifest);values.put("createdUtc",Instant.now().toString());values.put("state","PRECHECK");values.put("mysqlPort",scope.port());
        Files.writeString(journal,new ObjectMapper().writeValueAsString(values));return journal;
    }
    private static void updateJournal(Path journal,String state) throws Exception {
        var mapper=new ObjectMapper();var document=mapper.readTree(Files.readString(journal));((com.fasterxml.jackson.databind.node.ObjectNode)document).put("state",state).put("updatedUtc",Instant.now().toString());Files.writeString(journal,mapper.writeValueAsString(document));
    }
    private static String scalar(Connection connection,String sql) throws SQLException {try(var statement=connection.createStatement();var rows=statement.executeQuery(sql)){if(!rows.next())throw new SQLException("Missing maintenance query result");return rows.getString(1);}}
    private static void execute(Connection connection,String sql) throws SQLException {try(var statement=connection.createStatement()){statement.execute(sql);}}
}
