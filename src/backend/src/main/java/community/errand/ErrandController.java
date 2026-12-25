package community.errand;

import community.common.ApiErrorHandler.ErrorResponse;
import community.common.ApiException;
import community.common.Inputs.Paging;
import community.common.RequestAccess;
import community.errand.domain.Cancellation;
import community.errand.domain.DisputeResolution;
import community.errand.domain.ErrandTask;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Set;

import static community.common.Inputs.*;
import static community.errand.ErrandService.positive;

@RestController
class ErrandController {
    private final ErrandService tasks;
    private final CancellationService cancellations;
    private final DisputeService disputes;
    private final RequestAccess access;
    private final HttpServletRequest request;

    ErrandController(ErrandService tasks,CancellationService cancellations,DisputeService disputes,
                     RequestAccess access,HttpServletRequest request) {
        this.tasks=tasks;
        this.cancellations=cancellations;
        this.disputes=disputes;
        this.access=access;
        this.request=request;
    }

    @ModelAttribute
    void privateResponse(HttpServletResponse response) {
        response.setHeader("Cache-Control","private, no-store");
    }

    @ExceptionHandler(ErrandTask.Rejected.class)
    ResponseEntity<ErrorResponse> rejected(ErrandTask.Rejected ex) {
        int status=switch (ex.code()) {
            case INVALID_INPUT, SELF_ACCEPT -> 400;
            case RESOURCE_UNAVAILABLE -> 404;
            case PERMISSION_DENIED, FORBIDDEN -> 403;
            default -> 409;
        };
        String message=switch (ex.code()) {
            case SELF_ACCEPT -> "不能接自己发布的任务";
            case RESOURCE_UNAVAILABLE -> "记录不存在或不可访问";
            case PERMISSION_DENIED, FORBIDDEN -> "无权进行此操作";
            case CANCELLATION_PENDING -> "请先处理取消申请";
            case CANCELLATION_CLOSED -> "申请已失效，请刷新";
            case DISPUTE_CONFLICT -> "请复核任务进度、最新发言和确认依据";
            case TASK_STATE_CONFLICT -> "任务已过期或进度已变化，请刷新";
            default -> "请检查输入";
        };
        return ResponseEntity.status(status).body(new ErrorResponse(ex.code().name(),message));
    }

    @ExceptionHandler({org.springframework.dao.DataAccessException.class,org.springframework.transaction.TransactionException.class})
    ResponseEntity<ErrorResponse> unavailable() {
        return ResponseEntity.status(503).body(new ErrorResponse("SERVICE_UNAVAILABLE","服务暂不可用，请稍后重试"));
    }

    private long actor(String... allowed) {
        queryKeys(request,Set.of(allowed));
        return access.required();
    }

    private Paging page() {
        return new Paging(number("page",1),number("pageSize",20));
    }

    private Integer number(String name,Integer fallback) {
        var raw=request.getParameter(name);
        if (raw==null) return fallback;
        if (!raw.matches("[0-9]{1,10}")) throw ApiException.invalid();
        try { return Integer.valueOf(raw); }
        catch (NumberFormatException e) { throw ApiException.invalid(); }
    }

    private static ResponseEntity<Object> response(ErrandStore.Result result) {
        return ResponseEntity.status(result.status()).body(result.value());
    }

    private static String field(Map<String,Object> body,String name) {
        keys(body,Set.of(name));
        return text(body.get(name),2000,true);
    }

    @GetMapping("/errands")
    Object list(@RequestParam(required=false) ErrandTask.Status status) {
        long user=actor("status","minRewardCents","maxRewardCents","page","pageSize");
        if (status==null && request.getParameter("status")!=null) throw ApiException.invalid();
        return tasks.list(user,null,status,number("minRewardCents",null),number("maxRewardCents",null),page());
    }

    @GetMapping("/me/errands")
    Object mine() {
        return tasks.list(actor("role","page","pageSize"),text(request.getParameter("role"),12,false),
                null,null,null,page());
    }

    @GetMapping("/errands/{task}")
    Object detail(@PathVariable String task) { return tasks.detail(actor(),id(task)); }

    @GetMapping("/errands/{task}/private-handover")
    Object handover(@PathVariable String task) { return tasks.handover(actor(),id(task),false); }

    @GetMapping("/admin/errands/{task}/private-handover")
    Object privateRead(@PathVariable String task) { return tasks.handover(actor(),id(task),true); }

    @PostMapping("/errands")
    Object publish(@RequestHeader("Idempotency-Key") String key,@RequestBody Map<String,Object> body) {
        return response(tasks.publish(actor(),key,body));
    }

    @PostMapping("/errands/{task}/accept")
    Object accept(@PathVariable String task,@RequestBody(required=false) byte[] body) {
        requireNoBody(body);
        return tasks.accept(actor(),id(task));
    }

    @PostMapping("/errands/{task}/submit-completion")
    Object submit(@PathVariable String task,@RequestBody(required=false) byte[] body) {
        requireNoBody(body);
        return cancellations.complete(actor(),id(task),false);
    }

    @PostMapping("/errands/{task}/confirm-completion")
    Object confirm(@PathVariable String task,@RequestBody(required=false) byte[] body) {
        requireNoBody(body);
        return cancellations.complete(actor(),id(task),true);
    }

    @PostMapping("/errands/{task}/cancellations")
    Object cancel(@PathVariable String task,@RequestBody Map<String,Object> body) {
        return response(cancellations.request(actor(),id(task),field(body,"reason")));
    }

    @GetMapping("/cancellations/{rid}")
    Object cancellation(@PathVariable String rid) { return cancellations.get(actor(),id(rid)); }

    @PostMapping("/cancellations/{rid}/decision")
    Object decision(@PathVariable String rid,@RequestBody Map<String,Object> body) {
        var action=switch (field(body,"decision")) {
            case "APPROVE" -> Cancellation.Action.APPROVE;
            case "REJECT" -> Cancellation.Action.REJECT;
            default -> throw ApiException.invalid();
        };
        return cancellations.respond(actor(),id(rid),action);
    }

    @PostMapping("/cancellations/{rid}/withdraw")
    Object withdraw(@PathVariable String rid,@RequestBody(required=false) byte[] body) {
        requireNoBody(body);
        return cancellations.respond(actor(),id(rid),Cancellation.Action.WITHDRAW);
    }

    @PostMapping("/errands/{task}/disputes")
    Object open(@PathVariable String task,@RequestBody Map<String,Object> body) {
        return response(disputes.open(actor(),id(task),field(body,"description")));
    }

    @GetMapping("/disputes/{did}")
    Object dispute(@PathVariable String did) { return disputes.get(actor(),id(did),false); }

    @GetMapping("/disputes/{did}/messages")
    Object messages(@PathVariable String did) {
        return disputes.messages(actor("page","pageSize"),id(did),false,page());
    }

    @PostMapping("/disputes/{did}/messages")
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    Object send(@PathVariable String did,@RequestBody Map<String,Object> body) {
        return disputes.send(actor(),id(did),field(body,"content"));
    }

    @GetMapping("/admin/errand-disputes")
    Object cases() {
        return disputes.list(actor("status","page","pageSize"),request.getParameter("status"),page());
    }

    @GetMapping("/admin/errand-disputes/{did}")
    Object caseDetail(@PathVariable String did) { return disputes.get(actor(),id(did),true); }

    @GetMapping("/admin/errand-disputes/{did}/messages")
    Object caseMessages(@PathVariable String did) {
        return disputes.messages(actor("page","pageSize"),id(did),true,page());
    }

    @PostMapping("/admin/errand-disputes/{did}/resolution")
    Object resolve(@PathVariable String did,@RequestBody Map<String,Object> body) {
        keys(body,Set.of("opinion","action","expectedVersion","expectedMessageCount","reason","confirmationRef"));
        var action=switch (text(body.get("action"),10,false)) {
            case "NONE" -> DisputeResolution.Action.NONE;
            case "COMPLETE" -> DisputeResolution.Action.COMPLETE;
            default -> throw ApiException.invalid();
        };
        return disputes.resolve(actor(),id(did),new DisputeResolution.Command(action,
                positive(body.get("expectedVersion")),positive(body.get("expectedMessageCount")),
                text(body.get("opinion"),2000,true),
                body.get("reason")==null ? null : text(body.get("reason"),2000,true),
                body.get("confirmationRef")==null ? null : text(body.get("confirmationRef"),128,true)));
    }
}
