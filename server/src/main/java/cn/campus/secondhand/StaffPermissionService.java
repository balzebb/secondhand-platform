package cn.campus.secondhand;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@Service
public class StaffPermissionService {
    public record Permission(String code, String label, String menu, String kind, boolean serviceAllowed) {}
    public static final List<Permission> CATALOG = List.of(
        new Permission("overview:read","运营概览","overview","MENU",false),
        new Permission("member:read","用户管理","members","MENU",false),
        new Permission("member:status","停用/恢复会员","members","BUTTON",false),
        new Permission("product:read","商品治理","products","MENU",false),
        new Permission("report:read","举报复核","reports","MENU",false),
        new Permission("report:review","复核举报与处罚","reports","BUTTON",false),
        new Permission("refund:read","退款终审","refunds","MENU",false),
        new Permission("refund:decide","批准/拒绝退款","refunds","BUTTON",false),
        new Permission("ticket:read","客服工单","tickets","MENU",true),
        new Permission("ticket:accept","受理工单","tickets","BUTTON",true),
        new Permission("ticket:escalate","上报工单","tickets","BUTTON",true),
        new Permission("ticket:resolve","解决工单","tickets","BUTTON",true),
        new Permission("ticket:close","关闭工单","tickets","BUTTON",true),
        new Permission("ticket:chat","开启会话/回复","tickets","BUTTON",true),
        new Permission("ticket:evidence","读取工单私有凭证","tickets","BUTTON",true),
        new Permission("appeal:read","申诉终审","appeals","MENU",false),
        new Permission("appeal:decide","通过/驳回申诉","appeals","BUTTON",false),
        new Permission("audit:read","操作审计","audits","MENU",false),
        new Permission("assistant-audit:read","助手调用审计","assistant-audits","MENU",false),
        new Permission("flow:read","交易流水","transaction-flows","MENU",false),
        new Permission("flow:review","总管审核流水","transaction-flows","BUTTON",false),
        new Permission("statistics:read","运营统计","statistics","MENU",false),
        new Permission("evidence:read","读取治理/退款私有凭证","","BUTTON",false),
        new Permission("staff:read","工作人员管理","staff","MENU",false),
        new Permission("staff:manage","创建/停用/恢复/转交/退休工作人员","staff","BUTTON",false),
        new Permission("rbac:manage","角色权限","permissions","MENU",false)
    );
    private final JdbcTemplate db;
    private final boolean personalEnabled;
    private final com.fasterxml.jackson.databind.ObjectMapper json=new com.fasterxml.jackson.databind.ObjectMapper();
    public StaffPermissionService(JdbcTemplate db,org.springframework.transaction.PlatformTransactionManager transactions) {
        this.db=db;
        new org.springframework.transaction.support.TransactionTemplate(transactions).executeWithoutResult(status -> {
            for(String role:List.of("ADMIN","SERVICE")) {
                if(db.update("INSERT IGNORE INTO sh_staff_role(code) VALUES (?)",role)==1) {
                    for(String code:ceiling(role)) db.update("INSERT INTO sh_staff_role_permission(role_code,permission_code) VALUES (?,?)",role,code);
                }
            }
        });
        personalEnabled=Integer.valueOf(1).equals(db.queryForObject("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='sh_staff_permission_profile'",Integer.class));
    }
    public boolean personalEnabled(){return personalEnabled;}
    public void initializePersonal(long staffId,String role){
        if(personalEnabled && "SERVICE".equals(role))
            db.update("INSERT INTO sh_staff_permission_profile(staff_id,permissions) VALUES (?,?)",staffId,encode(granted(role)));
    }
    String encode(Set<String> grants){
        try{return json.writeValueAsString(new TreeSet<>(grants));}
        catch(com.fasterxml.jackson.core.JsonProcessingException failure){throw new IllegalStateException("Cannot encode permission profile",failure);}
    }
    Set<String> decode(String value){
        try{
            var node=json.readTree(value);
            if(node==null || !node.isArray())throw new IllegalArgumentException();
            var requested=new ArrayList<String>();
            for(var code:node){if(!code.isTextual())throw new IllegalArgumentException();requested.add(code.textValue());}
            return validatedGrants("SERVICE",requested);
        }catch(Exception invalid){throw new ResponseStatusException(HttpStatus.FORBIDDEN,"个人权限配置无效，请联系管理员");}
    }
    public Set<String> granted(String role,long staffId){
        if(!personalEnabled || !"SERVICE".equals(role))return granted(role);
        boolean locked=org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive();
        var roleGrants=new LinkedHashSet<>(db.queryForList("SELECT permission_code FROM sh_staff_role_permission WHERE role_code=? ORDER BY permission_code"+(locked?" FOR SHARE":""),String.class,role));
        roleGrants.retainAll(ceiling(role));
        var profiles=db.queryForList("SELECT permissions FROM sh_staff_permission_profile WHERE staff_id=?"+(locked?" FOR SHARE":""),String.class,staffId);
        if(profiles.size()!=1)return Set.of();
        roleGrants.retainAll(decode(profiles.get(0)));
        return roleGrants;
    }
    public void require(String role,long staffId,String code){requireGranted(granted(role,staffId),code);}
    public Set<String> ceiling(String role) {
        Set<String> result=new LinkedHashSet<>();
        for(Permission permission:CATALOG) {
            if("SUPER_ADMIN".equals(role) || "ADMIN".equals(role) && !Set.of("rbac:manage","flow:review").contains(permission.code())
                || "SERVICE".equals(role) && permission.serviceAllowed()) result.add(permission.code());
        }
        return result;
    }
    public Set<String> granted(String role) {
        if("SUPER_ADMIN".equals(role))return ceiling(role);
        Set<String> result=new LinkedHashSet<>(db.queryForList("SELECT permission_code FROM sh_staff_role_permission WHERE role_code=? ORDER BY permission_code",String.class,role));
        result.retainAll(ceiling(role));
        return result;
    }
    public Set<String> validatedGrants(String role,List<String> requested) {
        if(requested==null || requested.size()>CATALOG.size())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"权限清单无效");
        Set<String> grants=new LinkedHashSet<>(requested);
        if(grants.size()!=requested.size() || !ceiling(role).containsAll(grants))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"权限重复、未知或超出该角色职责边界");
        for(Permission permission:CATALOG) {
            if(grants.contains(permission.code()) && permission.kind().equals("BUTTON") && !permission.menu().isEmpty()
                && CATALOG.stream().noneMatch(parent->parent.kind().equals("MENU") && parent.menu().equals(permission.menu()) && grants.contains(parent.code())))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"操作权限必须同时授予所属菜单读取权限");
        }
        return Collections.unmodifiableSet(grants);
    }
    public void require(String role,String code) {
        requireGranted(granted(role),code);
    }
    private void requireGranted(Set<String> grants,String code) {
        Permission permission=CATALOG.stream().filter(p->p.code().equals(code)).findFirst().orElse(null);
        boolean parentGranted=permission!=null && (permission.kind().equals("MENU") || permission.menu().isEmpty()
            || CATALOG.stream().anyMatch(p->p.kind().equals("MENU") && p.menu().equals(permission.menu()) && grants.contains(p.code())));
        if(!grants.contains(code) || !parentGranted)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"当前角色未获授权："+code);
    }
    public Map<String,Object> describe(String role) {
        return describeGranted(role,granted(role));
    }
    public Map<String,Object> describe(String role,long staffId){return describeGranted(role,granted(role,staffId));}
    private Map<String,Object> describeGranted(String role,Set<String> grants){
        return Map.of("role",role,"permissions",grants,"menus",CATALOG.stream().filter(p->p.kind().equals("MENU") && grants.contains(p.code())).map(Permission::menu).toList(),"features",Map.of("staffLifecycle",true,"staffPersonalPermissions",personalEnabled,"ticketPriority",personalEnabled));
    }
    public static String endpoint(String controller,String method) {
        if(controller.equals("StaffPersonalPermissionController") && Set.of("get","update").contains(method))return "staff:manage";
        if(controller.equals("StaffLifecycleController") && Set.of("retire","transfer").contains(method))return "staff:manage";
        if(controller.equals("OpenApiWebMvcResource") && Set.of("openapiJson","openapiYaml").contains(method))return "audit:read";
        if(controller.equals("RolePermissionController"))return switch(method){case "mine" -> "SELF";case "list","update" -> "rbac:manage";default -> "UNMAPPED";};
        if(controller.equals("AssistantAuditController") && method.equals("list"))return "assistant-audit:read";
        if(controller.equals("TransactionFlowController"))return switch(method){case "list" -> "flow:read";case "review" -> "flow:review";default -> "UNMAPPED";};
        if(controller.equals("TicketPriorityController"))return method.equals("adjust")?"ticket:resolve":"UNMAPPED";
        if(controller.equals("OperationsStatisticsController") && method.equals("statistics"))return "statistics:read";
        if(controller.equals("TicketChatController"))return switch(method){case "start","staffSend" -> "ticket:chat";case "staffMessages","staffSession","staffUnread" -> "ticket:read";default -> "UNMAPPED";};
        if((controller.equals("TicketMaterialController") || controller.equals("AssistantHandoffController")) && method.equals("staff"))return "ticket:read";
        if(controller.equals("EvidenceController"))return switch(method){case "ticketEvidence","ticketFile" -> "ticket:evidence";case "staffList","staffFile" -> "evidence:read";default -> "UNMAPPED";};
        if(!controller.equals("ApiController"))return "UNMAPPED";
        return switch(method) {
            case "adminLogin","adminLogout","adminMe","changeAdminPassword" -> "SELF";
            case "staff" -> "staff:read";
            case "createStaff","staffStatus" -> "staff:manage";
            case "overview" -> "overview:read";
            case "members" -> "member:read";
            case "memberStatus" -> "member:status";
            case "adminProducts" -> "product:read";
            case "reports" -> "report:read";
            case "reviewMemberReport","review","spotCheck" -> "report:review";
            case "refunds","adminRefundHistory" -> "refund:read";
            case "refundDecision" -> "refund:decide";
            case "tickets","staffTicketHistory","handleTicket" -> "ticket:read";
            case "audits" -> "audit:read";
            case "appeals" -> "appeal:read";
            case "archiveHistory" -> "audit:read";
            case "appealDecision" -> "appeal:decide";
            case "adminOrderHistory" -> "flow:read";
            default -> "UNMAPPED";
        };
    }
}
