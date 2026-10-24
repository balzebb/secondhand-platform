package cn.campus.secondhand;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.*;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.*;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.util.*;

@Configuration
public class OpenApiConfiguration {
    @Bean OpenAPI marketApi(){
        return new OpenAPI().info(new Info().title("校园二手交易平台 API").version("1.0.0")
            .description("本平台只读接口说明。模拟支付与物流，不接入真实支付；会员/后台令牌相互隔离，角色权限和数据归属由服务器校验。未列出具体字段的动态 Map 请求/响应仍需结合详细设计核对。"))
            .components(new Components().addSecuritySchemes("bearerToken",new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("opaque session token")));
    }
    private static ObjectSchema object(String... fields){
        var schema=new ObjectSchema();
        for(String field:fields){String[] parts=field.split(":");Schema<?> property=switch(parts[1]){case "id" -> new IntegerSchema().format("int64").minimum(java.math.BigDecimal.ONE);case "number" -> new NumberSchema();case "boolean" -> new BooleanSchema();default -> new StringSchema();};
            if(Set.of("password","currentPassword","newPassword").contains(parts[0]))property.maxLength(64).description("最多 64 个字符，且 UTF-8 编码不能超过 72 字节；服务器沿用首尾空白去除规则。会员至少 6 位，工作人员新密码至少 10 位。");
            schema.addProperty(parts[0],property);
        }
        return schema;
    }
    private static void body(OpenAPI api,String path,String method,Schema<?> schema,String... required){
        var item=api.getPaths().get(path);if(item==null)return;
        var operation=item.readOperationsMap().get(io.swagger.v3.oas.models.PathItem.HttpMethod.valueOf(method));
        if(operation==null)return;
        schema.required(List.of(required));
        operation.setRequestBody(new io.swagger.v3.oas.models.parameters.RequestBody().required(true).content(new Content().addMediaType("application/json",new MediaType().schema(schema))));
    }
    private static ObjectSchema addressRequest(){
        var schema=new ObjectSchema();
        schema
            .addProperty("recipientName",new StringSchema().minLength(1).maxLength(64).description("收件人；服务器去除首尾空白后校验长度。"))
            .addProperty("phone",new StringSchema().minLength(6).maxLength(20).pattern("[+0-9][0-9 -]{5,19}").description("联系电话；服务器去除首尾空白后校验。"))
            .addProperty("detail",new StringSchema().minLength(1).maxLength(500).description("详细地址；服务器去除首尾空白后校验长度。"))
            .addProperty("isDefault",new BooleanSchema().description("可省略；首个地址自动设为默认。编辑后若没有默认地址，服务器选择仍有效的最早地址。"));
        return schema;
    }
    private static ObjectSchema productRequest(){
        var schema=new ObjectSchema();
        schema.addProperty("title",new StringSchema().minLength(1).maxLength(120).description("标题，去除首尾空白后校验。"));
        schema.addProperty("price",new NumberSchema().minimum(new java.math.BigDecimal("0.01")).maximum(new java.math.BigDecimal("99999999.99")).multipleOf(new java.math.BigDecimal("0.01")).description("以元为单位，最多两位有效小数；不自动舍入。"));
        schema.addProperty("category",new StringSchema().maxLength(32)._default("生活用品"));
        schema.addProperty("description",new StringSchema().maxLength(2000)._default(""));
        schema.addProperty("conditionLevel",new IntegerSchema()._enum(List.of(7,8,9))._default(8).description("7=七成新，8=八成新，9=九成新；省略时默认八成新。"));
        return schema;
    }
    private static void addressResponses(OpenAPI api){
        var address=new ObjectSchema()
            .addProperty("id",new IntegerSchema().format("int64"))
            .addProperty("recipient_name",new StringSchema())
            .addProperty("phone",new StringSchema())
            .addProperty("detail",new StringSchema())
            .addProperty("is_default",new BooleanSchema());
        api.getComponents().addSchemas("MemberAddress",address);
        for(String path:List.of("/api/addresses","/api/addresses/{id}","/api/addresses/{id}/default")){
            var item=api.getPaths().get(path);if(item==null)continue;
            item.readOperationsMap().forEach((method,operation)->{
                Schema<?> data=method==PathItem.HttpMethod.GET?new ArraySchema().items(new Schema<>().$ref("#/components/schemas/MemberAddress")):
                    method==PathItem.HttpMethod.DELETE||path.endsWith("/default")?new BooleanSchema():new Schema<>().$ref("#/components/schemas/MemberAddress");
                var envelope=new ObjectSchema().addProperty("code",new IntegerSchema()._enum(List.of(0)))
                    .addProperty("message",new StringSchema()._enum(List.of("ok"))).addProperty("data",data).required(List.of("code","message","data"));
                operation.getResponses().addApiResponse("200",new ApiResponse().description("操作成功；只返回当前会员本人地址。")
                    .content(new Content().addMediaType("application/json",new MediaType().schema(envelope))));
            });
        }
    }
    private static void recoveryResponses(OpenAPI api) {
        var state=new ObjectSchema()
            .addProperty("configured",new BooleanSchema())
            .addProperty("generation",new IntegerSchema().format("int64").minimum(java.math.BigDecimal.ZERO))
            .addProperty("expiresAt",new StringSchema().pattern("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(\\.[0-9]{1,9})?").description("未配置时省略；数据库本地时间，Asia/Shanghai，无时区后缀，不是RFC3339带偏移date-time。"))
            .addProperty("used",new BooleanSchema()).addProperty("expired",new BooleanSchema());
        state.required(List.of("configured","generation","used","expired"));state.additionalProperties(false);
        var issued=new ObjectSchema()
            .addProperty("recoveryCode",new StringSchema().minLength(43).maxLength(43).pattern("[A-Za-z0-9_-]{43}").description("随机256位离线凭证，仅本次响应返回，请妥善保存；禁止在日志或浏览器持久化。"))
            .addProperty("generation",new IntegerSchema().format("int64").minimum(java.math.BigDecimal.ONE))
            .addProperty("expiresAt",new StringSchema().pattern("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(\\.[0-9]{1,9})?").description("生成后180天；Asia/Shanghai本地时间，无时区后缀。"));
        issued.required(List.of("recoveryCode","generation","expiresAt"));issued.additionalProperties(false);
        var availability=new ObjectSchema().addProperty("enabled",new BooleanSchema());
        availability.required(List.of("enabled"));availability.additionalProperties(false);
        api.getComponents().addSchemas("RecoveryStatus",state).addSchemas("RecoveryIssued",issued).addSchemas("RecoveryAvailability",availability);
        for(String path:List.of("/api/auth/recovery-code","/api/auth/recover-password","/api/auth/recovery-availability","/api/auth/change-password")) {
            var item=api.getPaths().get(path);if(item==null)continue;
            item.readOperationsMap().forEach((method,operation)->{
                Schema<?> data=path.endsWith("recovery-availability")?new Schema<>().$ref("#/components/schemas/RecoveryAvailability"):
                    path.endsWith("recovery-code") && method==PathItem.HttpMethod.GET?new Schema<>().$ref("#/components/schemas/RecoveryStatus"):
                    path.endsWith("recovery-code") && method==PathItem.HttpMethod.POST?new Schema<>().$ref("#/components/schemas/RecoveryIssued"):new BooleanSchema();
                var envelope=new ObjectSchema().addProperty("code",new IntegerSchema()._enum(List.of(0)))
                    .addProperty("message",new StringSchema()._enum(List.of("ok"))).addProperty("data",data);
                envelope.required(List.of("code","message","data"));envelope.additionalProperties(false);
                operation.getResponses().addApiResponse("200",new ApiResponse().description("成功；敏感恢复操作不缓存，成功重置/改密后旧会话失效。")
                    .content(new Content().addMediaType("application/json",new MediaType().schema(envelope))));
                if(!path.endsWith("recovery-availability") && !path.endsWith("change-password"))
                    operation.getResponses().addApiResponse("429",new ApiResponse().description("实际远端地址或进程全局限流；固定一分钟窗口，不自动重试写入。")
                        .content(new Content().addMediaType("application/json",new MediaType().schema(new Schema<>().$ref("#/components/schemas/ApiError")))));
            });
        }
    }
    @Bean OpenApiCustomizer marketContract(){return api->{
        if(api.getComponents()==null)api.setComponents(new Components());
        api.getComponents().addSchemas("ApiError",new ObjectSchema().addProperty("code",new IntegerSchema()).addProperty("message",new StringSchema()).addProperty("traceId",new StringSchema()).required(List.of("code","message","traceId")));
        api.getPaths().forEach((path,item)->item.readOperationsMap().forEach((method,operation)->{
            if(operation.getParameters()!=null)operation.getParameters().removeIf(p->"Authorization".equalsIgnoreCase(p.getName()) && "header".equals(p.getIn()));
            String representative=path.replace("{id}",path.startsWith("/api/product-images/")?"12345678-1234-1234-1234-123456789abc":"1");
            boolean publicPath=SecurityConfiguration.publicRequest(method.name(),representative);
            operation.setSecurity(publicPath?new ArrayList<>():List.of(new SecurityRequirement().addList("bearerToken")));
            if(path.equals("/api/assistant/ask"))operation.setSecurity(List.of(new SecurityRequirement(),new SecurityRequirement().addList("bearerToken")));
            if(operation.getResponses()!=null)for(String status:List.of("400","401","403","404","409","500"))
                operation.getResponses().addApiResponse(status,new ApiResponse().description("请求参数、身份权限、对象归属、并发或服务错误；保留 HTTP 状态与追踪编号。")
                    .content(new Content().addMediaType("application/json",new MediaType().schema(new Schema<>().$ref("#/components/schemas/ApiError")))));
        }));
        body(api,"/api/auth/register","POST",object("username:text","password:text","nickname:text"),"username","password","nickname");
        for(String path:List.of("/api/auth/login","/api/admin/auth/login"))body(api,path,"POST",object("username:text","password:text"),"username","password");
        for(String path:List.of("/api/auth/change-password","/api/admin/auth/change-password"))body(api,path,"POST",object("currentPassword:text","newPassword:text"),"currentPassword","newPassword");
        for(String method:List.of("POST","DELETE"))body(api,"/api/auth/recovery-code",method,object("currentPassword:text"),"currentPassword");
        var recoveryRequest=object("username:text","recoveryCode:text","newPassword:text");
        recoveryRequest.getProperties().get("recoveryCode").minLength(43).maxLength(43).description("登录后预先保存的一次性离线恢复码；不发送短信或邮件。过期180天，错误5次限制15分钟。");
        body(api,"/api/auth/recover-password","POST",recoveryRequest,"username","recoveryCode","newPassword");
        recoveryResponses(api);
        body(api,"/api/products","POST",productRequest(),"title","price");
        body(api,"/api/products/{id}","PUT",productRequest(),"title","price");
        body(api,"/api/orders","POST",object("productId:id","addressId:id"),"productId","addressId");
        body(api,"/api/orders/{id}/reviews","POST",new ObjectSchema().addProperty("rating",new IntegerSchema().minimum(java.math.BigDecimal.ONE).maximum(new java.math.BigDecimal("5"))).addProperty("content",new StringSchema().maxLength(500)),"rating");
        body(api,"/api/admin/tickets/{id}/priority","POST",new ObjectSchema().addProperty("priority",new StringSchema()._enum(List.of("LOW","NORMAL","HIGH"))).addProperty("reason",new StringSchema().minLength(1).maxLength(500)),"priority","reason");
        body(api,"/api/admin/transaction-flows/{id}/review","POST",new ObjectSchema().addProperty("status",new StringSchema()._enum(List.of("APPROVED","EXCEPTION"))).addProperty("reason",new StringSchema().minLength(1).maxLength(500)).addProperty("version",new IntegerSchema().format("int64").minimum(java.math.BigDecimal.ZERO)),"status","reason","version");
        body(api,"/api/addresses","POST",addressRequest(),"recipientName","phone","detail");
        body(api,"/api/addresses/{id}","PUT",addressRequest(),"recipientName","phone","detail");
        addressResponses(api);
        body(api,"/api/refunds","POST",object("orderId:id","reason:text"),"orderId","reason");
        body(api,"/api/tickets","POST",object("subject:text","content:text","orderId:id"),"subject","content");
        body(api,"/api/tickets/{id}/materials","POST",object("requestId:text","content:text"),"requestId","content");
        for(String path:List.of("/api/tickets/{id}/messages","/api/admin/tickets/{id}/messages"))body(api,path,"POST",object("content:text","requestId:text"),"content");
        var imagePath=api.getPaths().get("/api/products/{id}/images");
        if(imagePath!=null && imagePath.getPost()!=null){
            var upload=imagePath.getPost();
            upload.setSummary("上传本人在售商品图片");
            upload.setDescription("发布商品后独立上传图片，不在商品发布 JSON 中传递 imageIds。每件商品最多 4 张；文件为 1 字节至 5 MiB 的真实 PNG/JPEG，单边不超过 4096、总像素不超过 1600 万。服务器解码并转存为 PNG，不信任文件扩展名或声明的 MIME。商品非在售或不属于本人时拒绝上传。");
            var multipart=new ObjectSchema();multipart.addProperty("file",new StringSchema().format("binary"));multipart.required(List.of("file"));
            upload.setRequestBody(new io.swagger.v3.oas.models.parameters.RequestBody().required(true)
                .content(new Content().addMediaType("multipart/form-data",new MediaType().schema(multipart))));
        }
    };}
}
