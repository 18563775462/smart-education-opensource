package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.tenant.core.aop.TenantIgnore;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.tenant.core.service.TenantFrameworkService;
import cn.iocoder.yudao.module.ai.service.education.v2.EducationAgentV2ModelProxyService;
import cn.iocoder.yudao.module.education.service.EduGradingJobService;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.function.Supplier;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/** Service-to-service, lease-scoped delegation. No browser tokens are persisted. */
@RestController
@Validated
@TenantIgnore
@RequestMapping("/ai/education-grading-worker")
public class EducationGradingWorkerController {
    @Resource private EduGradingJobService jobs;
    @Resource private AdminUserApi users;
    @Resource private PermissionApi permissions;
    @Resource private TenantFrameworkService tenants;
    @Resource private EducationAgentV2ModelProxyService models;
    @Value("${education.grading.worker-key:${EDU_GRADING_WORKER_KEY:}}") private String workerKey;

    public record Progress(@NotBlank String stage,@Size(max=20000) String providerState) {}
    public record Failure(@NotBlank @Pattern(regexp="[A-Z0-9_]{1,80}") String code,boolean retryable) {}

    void authenticate(String key) {
        if (workerKey==null || workerKey.length()<32 || key==null || key.length()>256
                || !MessageDigest.isEqual(workerKey.getBytes(StandardCharsets.UTF_8),key.getBytes(StandardCharsets.UTF_8)))
            throw new ServiceException(403,"后台处理服务未授权");
    }
    @PostMapping("/claim") @PermitAll
    public CommonResult<EduGradingJobService.Lease> claim(@RequestHeader(value="X-Grading-Worker-Key",required=false) String key) {
        authenticate(key);
        var lease=jobs.claim();
        if (lease==null) return success(null);
        try {
            return success(asOwner(lease.job().id(),lease.token(),()->new EduGradingJobService.Lease(
                    jobs.workerAuthorized(lease.job().id(),lease.token()),lease.token(),lease.providerState())));
        } catch (ServiceException ex) {
            jobs.fail(lease.job().id(),lease.token(),"AUTHORIZATION_OR_SOURCE_CHANGED",false);
            return success(null);
        }
    }
    @PostMapping("/{id}/heartbeat") @PermitAll
    public CommonResult<Boolean> heartbeat(@PathVariable Long id,@RequestHeader(value="X-Grading-Worker-Key",required=false) String key,
            @RequestHeader("X-Grading-Lease") String lease,@Valid @RequestBody Progress request) {
        authenticate(key);
        asOwner(id,lease,()->{jobs.workerAuthorized(id,lease);jobs.heartbeat(id,lease,request.stage,request.providerState);return true;});
        return success(true);
    }
    @GetMapping("/{id}/file") @PermitAll
    public void file(@PathVariable Long id,@RequestHeader(value="X-Grading-Worker-Key",required=false) String key,
            @RequestHeader("X-Grading-Lease") String lease,@RequestParam Long fileId,HttpServletResponse response) throws Exception {
        authenticate(key);
        var file=asOwner(id,lease,()->jobs.workerFile(id,lease,fileId));
        response.setHeader("Cache-Control","no-store, private");
        response.setHeader("X-Content-Type-Options","nosniff");
        response.setContentType(file.mimeType()); response.setContentLength(file.content().length);
        response.getOutputStream().write(file.content());
    }
    @PostMapping("/{id}/model") @PermitAll
    public CommonResult<EducationAgentV2ModelChatRespVO> model(@PathVariable Long id,
            @RequestHeader(value="X-Grading-Worker-Key",required=false) String key,@RequestHeader("X-Grading-Lease") String lease,
            @Valid @RequestBody EducationAgentV2ModelChatReqVO request) {
        authenticate(key);
        if (request.getTools()!=null && !request.getTools().isEmpty() || request.getAttachmentIds()!=null && !request.getAttachmentIds().isEmpty())
            throw new ServiceException(400,"批改模型不接受外部工具或附件编号");
        return success(asOwner(id,lease,()->{
            jobs.workerAuthorized(id,lease);
            return models.chat(request,jobs.workerOwner(id,lease).userId());
        }));
    }
    @PostMapping("/{id}/complete") @PermitAll
    public CommonResult<Boolean> complete(@PathVariable Long id,@RequestHeader(value="X-Grading-Worker-Key",required=false) String key,
            @RequestHeader("X-Grading-Lease") String lease,@Valid @RequestBody EduGradingJobService.Result result) {
        authenticate(key);
        return success(asOwner(id,lease,()->{jobs.complete(id,lease,result);return true;}));
    }
    @PostMapping("/{id}/fail") @PermitAll
    public CommonResult<Boolean> fail(@PathVariable Long id,@RequestHeader(value="X-Grading-Worker-Key",required=false) String key,
            @RequestHeader("X-Grading-Lease") String lease,@Valid @RequestBody Failure failure) {
        authenticate(key); jobs.fail(id,lease,failure.code,failure.retryable); return success(true);
    }

    <T> T asOwner(Long id,String lease,Supplier<T> action) {
        var owner=jobs.workerOwner(id,lease);
        var previous=SecurityContextHolder.getContext();
        Long tenant=TenantContextHolder.getTenantId(); boolean ignore=TenantContextHolder.isIgnore();
        try {
            TenantContextHolder.setIgnore(false); TenantContextHolder.setTenantId(owner.tenantId());
            tenants.validTenant(owner.tenantId());
            var user=users.validateUser(owner.userId());
            if (!permissions.hasAnyPermissions(owner.userId(),"edu:exam:score:query")
                    || !permissions.hasAnyPermissions(owner.userId(),"edu:agent:use"))
                throw new ServiceException(403,"任务创建人权限已撤销");
            var principal=new LoginUser().setId(user.getId()).setUserType(UserTypeEnum.ADMIN.getValue()).setTenantId(owner.tenantId());
            var context=SecurityContextHolder.createEmptyContext();
            context.setAuthentication(new UsernamePasswordAuthenticationToken(principal,null,List.of()));
            SecurityContextHolder.setContext(context);
            return action.get();
        } finally {
            SecurityContextHolder.setContext(previous);
            TenantContextHolder.setTenantId(tenant); TenantContextHolder.setIgnore(ignore);
        }
    }
}
