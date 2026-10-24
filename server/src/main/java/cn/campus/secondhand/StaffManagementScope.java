package cn.campus.secondhand;

import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class StaffManagementScope {
    static boolean serviceOnly(String actorRole){
        if("ADMIN".equals(actorRole))return true;
        if("SUPER_ADMIN".equals(actorRole))return false;
        throw forbidden();
    }
    static void requireTarget(String actorRole,String targetRole){
        boolean limited=serviceOnly(actorRole);
        if(limited&&!"SERVICE".equals(targetRole))throw forbidden();
        if(!limited&&"SUPER_ADMIN".equals(targetRole))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"不能变更系统总管账户");
        if(!Set.of("ADMIN","SERVICE").contains(targetRole==null?"":targetRole))throw forbidden();
    }
    private static ResponseStatusException forbidden(){return new ResponseStatusException(HttpStatus.FORBIDDEN,"当前角色只能管理职责范围内的工作人员；平台管理员仅能管理客服");}
}
