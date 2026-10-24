package cn.campus.secondhand;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class SchemaUpgradeCommand {
    private static final String LEASE="campus-secondhand-maintenance-v1";
    static final String NEW_VERSION_PATTERN="^0*4$";
    static void requireRequest(String[] args,String user,int port) {
        if(args.length>0&&("--upgrade-schema".equals(args[0])||"--check-normal-upgrade".equals(args[0])||"--upgrade-schema-v5".equals(args[0])||"--check-normal-upgrade-v5".equals(args[0]))){
            if(args.length!=3||!"campus_secondhand".equals(args[1])||args[2].isBlank()||!"root".equals(user)||port!=3307)throw new IllegalArgumentException("Normal upgrade requires maintenance root, normal instance, campus_secondhand and an explicit verified source-version backup manifest");
            return;
        }
        if(args.length!=2||!"--upgrade-isolated-schema".equals(args[0])||!"campus_secondhand".equals(args[1]))throw new IllegalArgumentException("Usage: --upgrade-isolated-schema campus_secondhand");
        if(!"root".equals(user)||port!=3308)throw new IllegalArgumentException("Staged upgrade only supports maintenance root in an explicit owned installation fixture; normal-instance upgrade is not enabled");
    }
    static void requireSource(List<SchemaVersionVerifier.Entry> entries) throws SQLException {
        requireSource(entries,3);
    }
    static void requireSource(List<SchemaVersionVerifier.Entry> entries,int version) throws SQLException {
        if(version!=3&&version!=4)throw new SQLException("Unsupported upgrade source");
        SchemaVersionVerifier.verifyEntries(entries,version);
    }
    static void run(String[] args) throws Exception {
        var scope=DatabaseInstanceScope.current();String user=System.getenv().getOrDefault("SECONDHAND_DB_USER","secondhand_app");
        requireRequest(args,user,scope.port());requireStopped(scope);
        int sourceVersion=args[0].endsWith("-v5")?4:3,targetVersion=sourceVersion+1;
        String password=java.util.Objects.requireNonNull(System.getenv("SECONDHAND_DB_PASSWORD"),"SECONDHAND_DB_PASSWORD is required"),url=scope.jdbcUrl(args[1]);
        try(var connection=DriverManager.getConnection(url,user,password)) {
            scope.verify(connection);
            if(!scalar(connection,"SELECT GET_LOCK('"+LEASE+"',0)").equals("1"))throw new SQLException("Another maintenance command owns the lease");
            boolean owned=false,started=false,complete=false;Path journal=null;
            try {
                if(!scalar(connection,"SELECT @@offline_mode").equals("0"))throw new SQLException("Refuse an existing maintenance window");
                requireNoClients(connection);
                if(!scalar(connection,"SELECT (SELECT COUNT(*) FROM mysql.user WHERE User='secondhand_app' AND Super_priv='Y')+(SELECT COUNT(*) FROM mysql.global_grants WHERE USER='secondhand_app' AND PRIV='CONNECTION_ADMIN')+(SELECT COUNT(*) FROM mysql.role_edges WHERE TO_USER='secondhand_app')").equals("0"))throw new SQLException("Application can bypass maintenance");
                requireSource(SchemaVersionVerifier.readEntries(connection),sourceVersion);
                SchemaVersionVerifier.verify(connection,url,user,password);
                new SchemaAdoptionVerifier().verifyMigrated(connection,SchemaAdoptionVerifier.Profile.CURRENT,sourceVersion);
                execute(connection,"SET GLOBAL offline_mode=ON");owned=true;requireNoClients(connection);requireStopped(scope);
                if(scope.port()==3307){
                    verifyNormalBackup(args[2],sourceVersion);requireNoClients(connection);requireStopped(scope);
                    if(args[0].startsWith("--check-normal-upgrade")){System.out.println("PASS normal V"+sourceVersion+" upgrade precheck: verified joint backup and candidate compatibility; no migration, history, business seed or credential changes");return;}
                }
                var before=snapshotBusiness(connection,sourceVersion);var history=history(connection,targetVersion);
                journal=createJournal(scope,args[1],sourceVersion,targetVersion);updateJournal(journal,"MIGRATING");started=true;
                var flyway=Flyway.configure().dataSource(url,user,password).locations("classpath:db/migration")
                    .baselineOnMigrate(false).cleanDisabled(true).validateOnMigrate(true).validateMigrationNaming(true).target(Integer.toString(targetVersion)).load();
                flyway.migrate();
                SchemaVersionVerifier.verify(connection,url,user,password);
                SchemaVersionVerifier.verifyEntries(SchemaVersionVerifier.readEntries(connection),targetVersion);
                new SchemaAdoptionVerifier().verifyMigrated(connection,SchemaAdoptionVerifier.Profile.CURRENT,targetVersion);
                if(!before.equals(snapshotBusiness(connection,sourceVersion)))throw new SQLException("Upgrade changed original business rows or complete table definitions");
                if(!history.equals(history(connection,targetVersion)))throw new SQLException("Upgrade changed existing migration history");
                if(targetVersion==4&&!scalar(connection,"SELECT COUNT(*) FROM sh_member_recovery").equals("0"))throw new SQLException("Upgrade unexpectedly seeded recovery credentials");
                updateJournal(journal,"COMPLETE");complete=true;
                System.out.println("PASS "+(scope.port()==3307?"normal":"isolated")+" V"+sourceVersion+" to V"+targetVersion+" upgrade: original business tables and prior history unchanged; no credentials issued");
            } catch(Exception failure) {
                if(journal!=null)updateJournal(journal,started?"RECOVERY_REQUIRED":"PRECHECK_FAILED");
                throw failure;
            } finally {
                try {
                    if(owned&&(!started||complete))execute(connection,"SET GLOBAL offline_mode=OFF");
                    else if(owned)System.err.println("RECOVERY_REQUIRED: migration may have changed nontransactional DDL; owned instance remains offline. Do not repair or resume automatically.");
                } finally {execute(connection,"DO RELEASE_LOCK('"+LEASE+"')");}
            }
        }
    }
    private static Map<String,String> snapshotBusiness(Connection connection,int sourceVersion) throws Exception {
        var result=new LinkedHashMap<String,String>();var tables=new ArrayList<String>();
        try(var statement=connection.createStatement();var rows=statement.executeQuery("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME NOT IN ('flyway_schema_history','sh_staff_permission_profile','sh_order_confirmation','sh_order_review','sh_transaction_flow_review','sh_ticket_priority'"+(sourceVersion==3?",'sh_member_recovery'":"")+") ORDER BY TABLE_NAME")) {while(rows.next())tables.add(rows.getString(1));}
        if(tables.size()!=(sourceVersion==3?27:28))throw new SQLException("Original table count mismatch");
        for(String table:tables) {
            if(!table.matches("sh_[a-z0-9_]+"))throw new SQLException("Unexpected snapshot table");
            var columns=new ArrayList<String>();
            try(var statement=connection.prepareStatement("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=? ORDER BY ORDINAL_POSITION")) {
                statement.setString(1,table);try(var rows=statement.executeQuery()){while(rows.next()){String column=rows.getString(1);if(!column.matches("[a-z_][a-z0-9_]*"))throw new SQLException("Unexpected snapshot column");columns.add("HEX(CAST(`"+column+"` AS BINARY))");}}
            }
            var hashes=new ArrayList<String>();
            try(var statement=connection.createStatement();var rows=statement.executeQuery("SELECT "+String.join(",",columns)+" FROM `"+table+"`")) {
                while(rows.next()) {
                    var digest=MessageDigest.getInstance("SHA-256");
                    for(int i=1;i<=columns.size();i++){String value=rows.getString(i);byte[] bytes=value==null?null:value.getBytes(StandardCharsets.UTF_8);digest.update(ByteBuffer.allocate(4).putInt(bytes==null?-1:bytes.length).array());if(bytes!=null)digest.update(bytes);}
                    hashes.add(HexFormat.of().formatHex(digest.digest()));
                }
            }
            hashes.sort(String::compareTo);
            try(var statement=connection.createStatement();var rows=statement.executeQuery("SHOW CREATE TABLE `"+table+"`")) {
                if(!rows.next())throw new SQLException("Missing table definition");
                result.put(table,rows.getString(2)+"\n"+hashes.size()+"\n"+String.join("\n",hashes));
            }
        }
        return result;
    }
    private static String history(Connection connection,int targetVersion) throws SQLException {
        var values=new ArrayList<String>();
        try(var statement=connection.createStatement();var rows=statement.executeQuery("SELECT JSON_ARRAY(installed_rank,version,description,type,script,checksum,installed_by,installed_on,execution_time,success) FROM flyway_schema_history WHERE version NOT REGEXP '"+"^0*"+targetVersion+"$"+"' ORDER BY installed_rank")){while(rows.next())values.add(rows.getString(1));}
        return String.join("\n",values);
    }
    private static Path createJournal(DatabaseInstanceScope scope,String schema,int sourceVersion,int targetVersion) throws Exception {
        Path directory=Path.of(scope.dataDirectory()).getParent().toAbsolutePath().normalize();
        if(!directory.toRealPath().equals(directory))throw new IllegalStateException("Redirected fixture directory");
        if(scope.port()==3307){
            directory=directory.resolve("maintenance");
            if(!Files.exists(directory))Files.createDirectory(directory);
            if(!directory.toRealPath().equals(directory))throw new IllegalStateException("Redirected normal maintenance directory");
        }
        Path journal=directory.resolve("upgrade-"+UUID.randomUUID()+".json");
        Files.writeString(journal,new ObjectMapper().writeValueAsString(Map.of("schema",schema,"sourceVersion",sourceVersion,"targetVersion",targetVersion,"state","PRECHECK","createdUtc",Instant.now().toString())));
        return journal;
    }
    private static void updateJournal(Path path,String state) throws Exception {
        var mapper=new ObjectMapper();var value=(com.fasterxml.jackson.databind.node.ObjectNode)mapper.readTree(Files.readString(path));
        value.put("state",state).put("updatedUtc",Instant.now().toString());Files.writeString(path,mapper.writeValueAsString(value));
    }
    private static void requireStopped(DatabaseInstanceScope scope) throws Exception {
        for(int port:scope.port()==3307?new int[]{48080,48082}:new int[]{48082}){
            try(var socket=new Socket()) {try{socket.connect(new InetSocketAddress("127.0.0.1",port),1000);}catch(ConnectException refused){continue;}throw new IllegalStateException(scope.port()==3307?"Project backend is still running":"Owned test backend is still running");}
        }
    }
    private static void verifyNormalBackup(String manifest,int sourceVersion) throws Exception {
        Path project=Path.of("E:/软件工程开发/secondhand-platform");
        var builder=new ProcessBuilder("C:/Windows/System32/WindowsPowerShell/v1.0/powershell.exe","-NoProfile","-ExecutionPolicy","Bypass","-File",project.resolve("校验正常升级备份.ps1").toString(),"-ManifestPath",manifest,"-SourceVersion",Integer.toString(sourceVersion)).inheritIO();
        builder.environment().put("SECONDHAND_MYSQL_ROOT_PASSWORD",java.util.Objects.requireNonNull(System.getenv("SECONDHAND_DB_PASSWORD"),"SECONDHAND_DB_PASSWORD is required"));
        builder.environment().put("PSModulePath","C:/Windows/System32/WindowsPowerShell/v1.0/Modules;C:/Program Files/WindowsPowerShell/Modules");
        if(builder.start().waitFor()!=0)throw new IllegalStateException("Verified normal source-version joint backup gate refused; no migration executed");
    }
    private static void requireNoClients(Connection connection) throws SQLException {if(!scalar(connection,"SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE ID<>CONNECTION_ID() AND COMMAND<>'Daemon'").equals("0"))throw new SQLException("Unowned clients are active; do not kill them");}
    private static String scalar(Connection connection,String query) throws SQLException {try(var statement=connection.createStatement();var rows=statement.executeQuery(query)){if(!rows.next())throw new SQLException("Missing upgrade control query result");return rows.getString(1);}}
    private static void execute(Connection connection,String query) throws SQLException {try(var statement=connection.createStatement()){statement.execute(query);}}
}
