package cn.campus.secondhand;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;

public final class SchemaAdoptionVerifier {
    public enum Profile { CURRENT, LEGACY }
    private static final Set<String> LEGACY_TABLES=Set.of("sh_product","sh_trade_order","sh_transaction_flow","sh_report","sh_refund_request","sh_support_ticket","sh_notice","sh_chat_message","sh_faq","sh_audit_log","sh_appeal","sh_member");
    private static final Set<String> INCREMENTAL_COLUMNS=Set.of("sh_admin.role","sh_admin.status","sh_report.source","sh_report.source_actor_id","sh_report.request_key","sh_product_image.deleted","sh_ticket_chat_message.request_id");
    private static final Set<String> INCREMENTAL_INDEXES=Set.of("sh_report.request_key","sh_ticket_chat_message.uq_ticket_message_request");
    private final ObjectMapper mapper=new ObjectMapper();
    private final JsonNode contract;
    private final JsonNode versionFour;
    private final JsonNode versionFive;
    private final JsonNode sixAdditions;
    private final JsonNode versionSix;
    private final JsonNode fiveAdditions;
    public SchemaAdoptionVerifier() throws IOException {
        try(var stream=new ClassPathResource("db/schema-contract.json").getInputStream()){contract=mapper.readTree(stream);}
        var expanded=contract.deepCopy();
        try(var stream=new ClassPathResource("db/schema-v4-additions.json").getInputStream()) {
            var additions=mapper.readTree(stream);
            for(String key:List.of("columns","indexes","tables"))
                ((com.fasterxml.jackson.databind.node.ArrayNode)expanded.get(key)).addAll((com.fasterxml.jackson.databind.node.ArrayNode)additions.get(key));
        }
        versionFour=expanded;
        try(var stream=new ClassPathResource("db/schema-v5-additions.json").getInputStream()){fiveAdditions=mapper.readTree(stream);}
        var five=versionFour.deepCopy();
        for(String key:List.of("columns","indexes","tables"))
            ((com.fasterxml.jackson.databind.node.ArrayNode)five.get(key)).addAll((com.fasterxml.jackson.databind.node.ArrayNode)fiveAdditions.get(key));
        versionFive=five;
        try(var stream=new ClassPathResource("db/schema-v6-additions.json").getInputStream()){sixAdditions=mapper.readTree(stream);}
        var six=versionFive.deepCopy();
        for(String key:List.of("columns","indexes","tables"))
            ((com.fasterxml.jackson.databind.node.ArrayNode)six.get(key)).addAll((com.fasterxml.jackson.databind.node.ArrayNode)sixAdditions.get(key));
        versionSix=six;
    }
    public void verify(Connection connection,Profile profile) throws SQLException,IOException {
        verify(connection,profile,false);
    }
    public void verifyRuntime(Connection connection) throws SQLException,IOException {
        verify(connection,Profile.CURRENT,true);
    }
    private void verify(Connection connection,Profile profile,boolean complete) throws SQLException,IOException {
        JsonNode columns=query(connection,"SELECT JSON_ARRAY(TABLE_NAME,COLUMN_NAME,COLUMN_TYPE,IS_NULLABLE,COLUMN_DEFAULT,EXTRA,COLLATION_NAME) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() ORDER BY TABLE_NAME,ORDINAL_POSITION");
        JsonNode indexes=query(connection,"SELECT JSON_ARRAY(TABLE_NAME,INDEX_NAME,NON_UNIQUE,SEQ_IN_INDEX,COLUMN_NAME,SUB_PART,INDEX_TYPE,COLLATION) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() ORDER BY TABLE_NAME,INDEX_NAME,SEQ_IN_INDEX");
        JsonNode tables=query(connection,"SELECT JSON_ARRAY(TABLE_NAME,ENGINE,TABLE_COLLATION) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() ORDER BY TABLE_NAME");
        verifyMetadata(columns,indexes,tables,profile,false,complete);
    }
    public void verifyMigrated(Connection connection,Profile originalProfile) throws SQLException,IOException {
        verifyMigrated(connection,originalProfile,3);
    }
    public void verifyMigrated(Connection connection,Profile originalProfile,int target) throws SQLException,IOException {
        if(target<1||target>6)throw new SQLException("Unsupported migration target");
        JsonNode columns=query(connection,"SELECT JSON_ARRAY(TABLE_NAME,COLUMN_NAME,COLUMN_TYPE,IS_NULLABLE,COLUMN_DEFAULT,EXTRA,COLLATION_NAME) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME<>'flyway_schema_history' ORDER BY TABLE_NAME,ORDINAL_POSITION");
        JsonNode indexes=query(connection,"SELECT JSON_ARRAY(TABLE_NAME,INDEX_NAME,NON_UNIQUE,SEQ_IN_INDEX,COLUMN_NAME,SUB_PART,INDEX_TYPE,COLLATION) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME<>'flyway_schema_history' ORDER BY TABLE_NAME,INDEX_NAME,SEQ_IN_INDEX");
        JsonNode tables=query(connection,"SELECT JSON_ARRAY(TABLE_NAME,ENGINE,TABLE_COLLATION) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME<>'flyway_schema_history' ORDER BY TABLE_NAME");
        verifyMetadata(columns,indexes,tables,originalProfile,target>=2,true,target);
        if(target>=4) {
            JsonNode foreign=query(connection,"SELECT JSON_ARRAY(k.CONSTRAINT_NAME,k.COLUMN_NAME,k.REFERENCED_TABLE_SCHEMA=DATABASE(),k.REFERENCED_TABLE_NAME,k.REFERENCED_COLUMN_NAME,r.UPDATE_RULE,r.DELETE_RULE) FROM information_schema.KEY_COLUMN_USAGE k JOIN information_schema.REFERENTIAL_CONSTRAINTS r ON r.CONSTRAINT_SCHEMA=k.CONSTRAINT_SCHEMA AND r.CONSTRAINT_NAME=k.CONSTRAINT_NAME WHERE k.TABLE_SCHEMA=DATABASE() AND k.TABLE_NAME='sh_member_recovery' AND k.REFERENCED_TABLE_NAME IS NOT NULL ORDER BY k.CONSTRAINT_NAME,k.ORDINAL_POSITION");
            verifyRecoveryOwnership(foreign);
        }
        if(target>=5){
            JsonNode foreign=query(connection,"SELECT JSON_ARRAY(k.TABLE_NAME,k.CONSTRAINT_NAME,k.COLUMN_NAME,k.REFERENCED_TABLE_SCHEMA=DATABASE(),k.REFERENCED_TABLE_NAME,k.REFERENCED_COLUMN_NAME,r.UPDATE_RULE,r.DELETE_RULE) FROM information_schema.KEY_COLUMN_USAGE k JOIN information_schema.REFERENTIAL_CONSTRAINTS r ON r.CONSTRAINT_SCHEMA=k.CONSTRAINT_SCHEMA AND r.CONSTRAINT_NAME=k.CONSTRAINT_NAME WHERE k.TABLE_SCHEMA=DATABASE() AND k.TABLE_NAME IN ('sh_staff_permission_profile','sh_order_confirmation','sh_order_review','sh_transaction_flow_review','sh_ticket_priority') AND k.REFERENCED_TABLE_NAME IS NOT NULL ORDER BY k.TABLE_NAME,k.CONSTRAINT_NAME,k.ORDINAL_POSITION");
            verifyFiveOwnership(foreign);
        }
        if(target>=6){
            JsonNode foreign=query(connection,"SELECT JSON_ARRAY(k.TABLE_NAME,k.CONSTRAINT_NAME,k.COLUMN_NAME,k.REFERENCED_TABLE_SCHEMA=DATABASE(),k.REFERENCED_TABLE_NAME,k.REFERENCED_COLUMN_NAME,r.UPDATE_RULE,r.DELETE_RULE) FROM information_schema.KEY_COLUMN_USAGE k JOIN information_schema.REFERENTIAL_CONSTRAINTS r ON r.CONSTRAINT_SCHEMA=k.CONSTRAINT_SCHEMA AND r.CONSTRAINT_NAME=k.CONSTRAINT_NAME WHERE k.TABLE_SCHEMA=DATABASE() AND k.TABLE_NAME='sh_member_favorite' AND k.REFERENCED_TABLE_NAME IS NOT NULL ORDER BY k.CONSTRAINT_NAME,k.ORDINAL_POSITION");
            verifySixOwnership(foreign);
        }
    }
    void verifySixOwnership(JsonNode foreign) throws SQLException {
        if(foreign==null||!foreign.isArray())throw new SQLException("Unsupported V6 favorite ownership constraints");
        var expected=new HashSet<String>();var actual=new HashSet<String>();
        for(var row:sixAdditions.get("foreign"))expected.add(row.toString());
        for(var row:foreign)if(!row.isArray()||row.size()!=8||!actual.add(row.toString()))throw new SQLException("Unsupported V6 favorite ownership constraints");
        if(!actual.equals(expected))throw new SQLException("Missing or changed V6 favorite ownership constraint");
    }
    void verifyFiveOwnership(JsonNode foreign) throws SQLException {
        if(foreign==null||!foreign.isArray())throw new SQLException("Unsupported V5 ownership constraints");
        var expected=new HashSet<String>();var actual=new HashSet<String>();
        for(var row:fiveAdditions.get("foreign"))expected.add(row.toString());
        for(var row:foreign)if(!row.isArray()||row.size()!=8||!actual.add(row.toString()))throw new SQLException("Unsupported V5 ownership constraints");
        if(!actual.equals(expected))throw new SQLException("Missing or changed V5 ownership constraint");
    }
    static void verifyRecoveryOwnership(JsonNode foreign) throws SQLException {
        if(foreign==null||!foreign.isArray()||foreign.size()!=1)throw new SQLException("Unsupported recovery ownership constraint");
        JsonNode row=foreign.get(0);
        if(!row.isArray()||row.size()!=7||!row.get(0).asText().equals("fk_recovery_member")||!row.get(1).asText().equals("member_id")
            ||!row.get(2).isBoolean()||!row.get(2).booleanValue()||!row.get(3).asText().equals("sh_member")||!row.get(4).asText().equals("id")
            ||!row.get(5).asText().equals("RESTRICT")||!row.get(6).asText().equals("RESTRICT"))throw new SQLException("Unsupported recovery ownership constraint");
    }
    void verifyMetadata(JsonNode columns,JsonNode indexes,JsonNode tables,Profile profile) throws SQLException {
        verifyMetadata(columns,indexes,tables,profile,false);
    }
    void verifyMetadata(JsonNode columns,JsonNode indexes,JsonNode tables,Profile profile,boolean migrated) throws SQLException {
        verifyMetadata(columns,indexes,tables,profile,migrated,migrated);
    }
    void verifyMetadata(JsonNode columns,JsonNode indexes,JsonNode tables,Profile profile,boolean migrated,boolean complete) throws SQLException {
        verifyMetadata(columns,indexes,tables,profile,migrated,complete,3);
    }
    void verifyMetadata(JsonNode columns,JsonNode indexes,JsonNode tables,Profile profile,boolean migrated,boolean complete,int target) throws SQLException {
        if(target<1||target>6)throw new SQLException("Unsupported migration target");
        JsonNode contract=target>=6?versionSix:target>=5?versionFive:target>=4?versionFour:this.contract;
        Set<String> required=new HashSet<>();
        for(JsonNode table:contract.get("tables"))if(migrated||complete||profile==Profile.CURRENT||LEGACY_TABLES.contains(table.get(0).asText()))required.add(table.get(0).asText());
        var expectedTables=keyed(contract.get("tables"),1);var actualTables=keyed(tables,1);
        if(!actualTables.keySet().equals(required))throw new SQLException("Schema table set is not a recognized "+profile+" profile");
        for(String key:required){
            JsonNode expected=expectedTables.get(key),actual=actualTables.get(key);
            if(!expected.get(1).equals(actual.get(1))||!compatibleCollation(expected.get(2),actual.get(2),key,profile))throw new SQLException("Unsupported table definition: "+key);
        }
        var expectedColumns=keyed(contract.get("columns"),2);var actualColumns=keyed(columns,2);
        for(var entry:actualColumns.entrySet()){
            String key=entry.getKey();JsonNode expected=expectedColumns.get(key),actual=entry.getValue();
            if(expected==null||actual.size()!=7)throw new SQLException("Unknown column: "+key);
            for(int i=2;i<6;i++){
                boolean expandedNotice=migrated&&key.equals("sh_notice.content")&&i==2&&actual.get(i).asText().equals("varchar(1000)");
                if(!expandedNotice&&!expected.get(i).equals(actual.get(i)))throw new SQLException("Unsupported column definition: "+key);
                if(migrated&&key.equals("sh_notice.content")&&i==2&&!expandedNotice)throw new SQLException("Notice migration is missing");
            }
            if(!compatibleCollation(expected.get(6),actual.get(6),actual.get(0).asText(),profile))throw new SQLException("Unsupported column collation: "+key);
            if(profile==Profile.LEGACY&&LEGACY_TABLES.contains(actual.get(0).asText())&&!actual.get(6).isNull()&&!actual.get(6).equals(actualTables.get(actual.get(0).asText()).get(2)))throw new SQLException("Unsupported legacy inherited collation: "+key);
        }
        for(var entry:expectedColumns.entrySet())if(required.contains(entry.getValue().get(0).asText())&&!actualColumns.containsKey(entry.getKey())&&(complete||!INCREMENTAL_COLUMNS.contains(entry.getKey())))throw new SQLException("Missing required column: "+entry.getKey());
        var expectedIndexes=keyed(contract.get("indexes"),2,3);var actualIndexes=keyed(indexes,2,3);
        for(var entry:actualIndexes.entrySet())if(!entry.getValue().equals(expectedIndexes.get(entry.getKey())))throw new SQLException("Unsupported index definition: "+entry.getKey());
        for(var entry:expectedIndexes.entrySet()){
            JsonNode expected=entry.getValue();String index=expected.get(0).asText()+"."+expected.get(1).asText();
            if(required.contains(expected.get(0).asText())&&!actualIndexes.containsKey(entry.getKey())&&(complete||!INCREMENTAL_INDEXES.contains(index)))throw new SQLException("Missing required index: "+index);
        }
        for(var entry:actualIndexes.entrySet()){
            String index=entry.getValue().get(0).asText()+"."+entry.getValue().get(1).asText();
            if(INCREMENTAL_INDEXES.contains(index))for(JsonNode expected:contract.get("indexes"))if(index.equals(expected.get(0).asText()+"."+expected.get(1).asText())&&!actualIndexes.containsKey(expected.get(0).asText()+"."+expected.get(1).asText()+"."+expected.get(3).asText()))throw new SQLException("Incomplete incremental index: "+index);
        }
    }
    private static boolean compatibleCollation(JsonNode expected,JsonNode actual,String table,Profile profile){
        return expected.equals(actual)||(profile==Profile.LEGACY&&LEGACY_TABLES.contains(table)&&!actual.isNull()&&Set.of("utf8mb4_unicode_ci","utf8mb4_0900_ai_ci").contains(actual.asText())&&!expected.isNull());
    }
    private static Map<String,JsonNode> keyed(JsonNode rows,int count,int...extra) throws SQLException {
        Map<String,JsonNode> result=new LinkedHashMap<>();
        for(JsonNode row:rows){
            if(!row.isArray()||row.size()<count)throw new SQLException("Malformed schema metadata");
            List<String> parts=new ArrayList<>();for(int i=0;i<count;i++)parts.add(row.get(i).asText());for(int i:extra)parts.add(row.get(i).asText());
            String key=String.join(".",parts);if(result.put(key,row)!=null)throw new SQLException("Duplicate schema metadata: "+key);
        }return result;
    }
    private JsonNode query(Connection connection,String sql) throws SQLException,IOException {
        var result=mapper.createArrayNode();try(var statement=connection.createStatement();var rows=statement.executeQuery(sql)){while(rows.next())result.add(mapper.readTree(rows.getString(1)));}return result;
    }
}
