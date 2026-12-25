package community;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.net.URI;
import java.net.http.*;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
        "spring.datasource.url=jdbc:h2:mem:forum_errand;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa","spring.datasource.password=","spring.flyway.enabled=false",
        "community.allowed-origins=http://localhost:5173"})
class ErrandHttpTest {
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired DataSource source;
    @Autowired community.errand.CancellationService cancellations;
    private static final JsonMapper JSON=JsonMapper.builder().build();
    private static final HttpClient CLIENT=HttpClient.newHttpClient();
    private static final String FORM="""
            {"summary":"代取资料","content":"图书馆取书","rewardCents":500,
             "deadlineAt":"2099-01-01T00:00:00Z","privateHandover":"北门暗号"}
            """;
    private static final String CANCEL="{\"reason\":\"计划变更\"}";
    private static final String YES="{\"decision\":\"APPROVE\"}";
    private static final String NO="{\"decision\":\"REJECT\"}";
    private static final String OPEN="{\"description\":\"请核对交接\"}";
    private static final String NONE="""
            {"opinion":"双方核实","expectedVersion":2,"expectedMessageCount":1,"action":"NONE"}
            """;
    private static final String COMPLETE="""
            {"opinion":"已核实","expectedVersion":3,"expectedMessageCount":1,"action":"COMPLETE",
             "reason":"确认已收到","confirmationRef":"internal-ref"}
            """;

    private static final String MYSQL=System.getenv("FORUM_TEST_MYSQL_URL");
    private static final boolean USING_MYSQL=MYSQL!=null && !MYSQL.isBlank();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        if (!USING_MYSQL) return;
        if (!MYSQL.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/community_m2m3_test(?:\\?.*)?"))
            throw new IllegalArgumentException("Only the isolated forum fixture is allowed");
        registry.add("spring.datasource.url",()->MYSQL);
        registry.add("spring.datasource.username",()->System.getenv().getOrDefault("FORUM_TEST_MYSQL_USER","root"));
        registry.add("spring.datasource.password",()->System.getenv().getOrDefault("FORUM_TEST_MYSQL_PASSWORD",""));
    }

    @AfterEach
    void cleanup() {
        if (!USING_MYSQL) return;
        assertThat(db.queryForObject("SELECT DATABASE()",String.class)).isEqualTo("community_m2m3_test");
        for (String table:List.of("errand_audit","errand_confirmation","errand_permission","dispute_handling_record",
                "dispute_message","task_dispute","cancellation_request","errand_task"))
            db.execute("DROP TABLE IF EXISTS "+table);
    }

    @BeforeEach
    void fixture() throws Exception {
        cleanup();
        testsupport.ForumFixtures.reset(db,source,USING_MYSQL);
        testsupport.ErrandFixtures.install(source,USING_MYSQL);
    }

    private record Reply(int status,JsonNode data) {
        String field(String key) { return data.get(key).asString(); }
        Reply expect(int code) { assertThat(status).as(data.toString()).isEqualTo(code); return this; }
    }

    private Reply call(int who,String path,String body,String key) throws Exception {
        var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api"+path))
                .timeout(java.time.Duration.ofSeconds(12));
        if (who!=0) b.header("Cookie","community_session=token"+Math.abs(who));
        if (who>0) b.header("Origin","http://localhost:5173");
        if (key!=null) b.header("Idempotency-Key",key);
        if (body!=null) b.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        var result=CLIENT.send(b.build(),HttpResponse.BodyHandlers.ofString());
        return new Reply(result.statusCode(),JSON.readTree(result.body()));
    }

    private Reply get(int who,String path) throws Exception { return call(who,path,null,null); }
    private Reply post(int who,String path,String body) throws Exception { return call(who,path,body,null); }
    private String publish() throws Exception { return "/errands/"+call(1,"/errands",FORM,"K").expect(201).field("taskId"); }
    private String accepted() throws Exception {
        var path=publish();
        post(2,path+"/accept","").expect(200);
        return path;
    }
    private void grant(String permission) { db.update("INSERT INTO errand_permission VALUES(3,?)",permission); }
    private int count(String table) { return db.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class); }

    private List<Reply> race(Callable<Reply> first,Callable<Reply> second) throws Exception {
        var barrier=new CyclicBarrier(2);
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var a=executor.submit(()->{barrier.await(5,TimeUnit.SECONDS); return first.call();});
            var b=executor.submit(()->{barrier.await(5,TimeUnit.SECONDS); return second.call();});
            return List.of(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS));
        }
    }

    @Test void authenticationValidationAndVisibility() throws Exception {
        get(0,"/errands").expect(401);
        call(-1,"/errands",FORM,"K").expect(403);
        call(1,"/errands",FORM.replace("500","0"),"K").expect(400);
        call(1,"/errands",FORM.replace("2099","2020"),"K").expect(400);
        grant("errand:publish:blocked");
        call(3,"/errands",FORM,"K").expect(403);
        var path=publish();
        post(1,path+"/accept","").expect(400);
        post(2,path+"/accept","{\"userId\":1}").expect(400);
        get(2,"/me/errands?role=publisher&userId=1").expect(400);
        get(2,"/errands?minRewardCents=501&maxRewardCents=500").expect(400);
        assertThat(get(2,"/errands?minRewardCents=500&maxRewardCents=500").expect(200).data.get("items").size()).isOne();
        db.update("UPDATE errand_task SET deadline_at=CURRENT_TIMESTAMP(6)");
        assertThat(get(2,"/errands").data.get("items").size()).isZero();
        assertThat(get(2,path).field("status")).isEqualTo("EXPIRED");
        post(2,path+"/accept","").expect(409);
        call(1,"/errands",FORM,"K").expect(200);
        assertThat(count("notification")).isZero();
    }

    @Test void concurrentPublishAndAccept() throws Exception {
        var pair=race(()->call(1,"/errands",FORM,"K"),()->call(1,"/errands",FORM,"K"));
        assertThat(pair).extracting(Reply::status).containsExactlyInAnyOrder(201,200);
        assertThat(pair.getFirst().field("taskId")).isEqualTo(pair.getLast().field("taskId"));
        call(1,"/errands",FORM.replace("500","700"),"K").expect(409);
        assertThat(count("errand_task")).isOne();
        var path="/errands/"+pair.getFirst().field("taskId")+"/accept";
        var result=race(()->post(2,path,""),()->post(3,path,""));
        assertThat(result).extracting(Reply::status).containsExactlyInAnyOrder(200,409);
        int winner=result.getFirst().status==200?2:3;
        assertThat(post(winner,path,"").expect(200).data.get("version").asInt()).isEqualTo(2);
        assertThat(count("notification")).isOne();
        call(1,"/errands",FORM,"k").expect(201);
    }

    @Test void privacyAndCompletion() throws Exception {
        var path=accepted();
        var other=get(3,path).expect(200);
        assertThat(other.data.toString()).doesNotContain("北门暗号","disputeIds","pendingCancellationId");
        assertThat(other.field("viewerRole")).isEqualTo("NONE");
        assertThat(get(2,"/me/errands?role=acceptor").data.get("items").size()).isOne();
        String privatePath=path+"/private-handover";
        get(3,privatePath).expect(404);
        assertThat(get(2,privatePath).field("privateHandover")).isEqualTo("北门暗号");
        grant("errand:dispute:handle");
        get(3,"/admin"+privatePath).expect(403);
        grant("errand:private:read");
        get(3,"/admin"+privatePath).expect(200);
        post(3,path+"/submit-completion","").expect(404);
        post(1,path+"/submit-completion","").expect(403);
        post(2,path+"/submit-completion","").expect(200);
        post(2,path+"/confirm-completion","").expect(403);
        assertThat(post(1,path+"/confirm-completion","").expect(200).data.get("version").asInt()).isEqualTo(4);
        post(1,path+"/confirm-completion","").expect(409);
        assertThat(count("notification")).isEqualTo(3);
    }

    @Test void directCancellationBlocksAcceptance() throws Exception {
        var path=publish();
        post(1,path+"/cancellations",CANCEL).expect(200);
        post(2,path+"/accept","").expect(409);
        assertThat(count("cancellation_request")).isZero();
    }

    @Test void consentAndRepeatDecision() throws Exception {
        var path=accepted();
        var cancel=path+"/cancellations";
        var rid=post(2,cancel,CANCEL).expect(201).field("requestId");
        var decision="/cancellations/"+rid+"/decision";
        post(2,cancel,CANCEL).expect(200);
        post(1,cancel,CANCEL).expect(409);
        post(2,decision,YES).expect(403);
        post(2,path+"/submit-completion","").expect(409);
        post(1,decision,YES).expect(200);
        post(1,decision,YES).expect(200);
        post(1,decision,NO).expect(409);
        assertThat(get(2,path).field("status")).isEqualTo("CANCELLED");
        assertThat(count("notification")).isEqualTo(3);
    }

    private void expire() {
        db.update("UPDATE cancellation_request SET created_at='2020-01-01',expires_at='2020-01-02'");
    }

    @Test void timeoutCommitsBeforeConflictAndDoesNotAffectNewRequest() throws Exception {
        var path=accepted();
        var rid=post(2,path+"/cancellations",CANCEL).field("requestId");
        expire();
        post(1,"/cancellations/"+rid+"/decision",YES).expect(409);
        assertThat(count("cancellation_request WHERE status='TIMED_OUT'")).isOne();
        var next=post(1,path+"/cancellations",CANCEL).expect(201).field("requestId");
        post(1,"/cancellations/"+rid+"/decision",YES).expect(409);
        post(2,"/cancellations/"+next+"/decision",NO).expect(200);
        var last=post(2,path+"/cancellations",CANCEL).expect(201).field("requestId");
        post(2,"/cancellations/"+last+"/withdraw","").expect(200);
        post(2,path+"/submit-completion","").expect(200);
        assertThat(count("notification WHERE event_id LIKE '%:TIMED_OUT'")).isEqualTo(2);
    }

    @Test void acceptanceAndNotificationAreAtomic() throws Exception {
        var path=publish();
        db.execute("ALTER TABLE notification ADD CONSTRAINT fail_accept CHECK (user_id<>1)");
        post(2,path+"/accept","").expect(503);
        assertThat(count("errand_task WHERE version=1 AND acceptor_id IS NULL AND accepted_at IS NULL")).isOne();
        db.execute("ALTER TABLE notification DROP CONSTRAINT fail_accept");
        post(3,path+"/accept","").expect(200);
        assertThat(count("notification")).isOne();
    }

    @Test void sweepExpiresOnlyOpenTasksAndDoesNotRepeatNotifications() throws Exception {
        var path=accepted();
        post(2,path+"/cancellations",CANCEL).expect(201);
        expire();
        call(1,"/errands",FORM,"sweep").expect(201);
        db.update("UPDATE errand_task SET deadline_at=CURRENT_TIMESTAMP(6)");
        cancellations.sweep();
        cancellations.sweep();
        assertThat(count("errand_task WHERE status='EXPIRED' AND version=2")).isOne();
        assertThat(count("errand_task WHERE status='ACCEPTED' AND version=2")).isOne();
        assertThat(count("notification WHERE event_id LIKE '%:TIMED_OUT'")).isEqualTo(2);
    }

    @Test void expiredDecisionRacesDelivery() throws Exception {
        var path=accepted();
        var rid=post(2,path+"/cancellations",CANCEL).field("requestId");
        expire();
        var result=race(()->post(1,"/cancellations/"+rid+"/decision",YES),()->post(2,path+"/submit-completion",""));
        assertThat(result.getFirst().expect(409).field("code")).isEqualTo("CANCELLATION_CLOSED");
        result.getLast().expect(200);
        assertThat(count("notification WHERE event_id LIKE '%:TIMED_OUT'")).isEqualTo(2);
        assertThat(count("errand_task WHERE status='AWAITING_CONFIRMATION' AND version=3")).isOne();
    }

    @Test void reapplyBeforeScanAndCheckOldDecision() throws Exception {
        var path=accepted();
        var rid=post(2,path+"/cancellations",CANCEL).field("requestId");
        expire();
        var next=post(1,path+"/cancellations",CANCEL).expect(201).field("requestId");
        assertThat(next).isNotEqualTo(rid);
        post(1,"/cancellations/"+rid+"/decision",YES).expect(409);
        assertThat(get(2,"/cancellations/"+next).expect(200).field("viewerRole")).isEqualTo("RESPONDER");
        assertThat(count("cancellation_request WHERE status='PENDING'")).isOne();
        assertThat(count("notification WHERE event_id LIKE '%:TIMED_OUT'")).isEqualTo(2);
    }

    @Test void newMessageInvalidatesReviewAndOnlyOneResolutionWins() throws Exception {
        String did=post(1,accepted()+"/disputes",OPEN).expect(201).field("id");
        String admin="/admin/errand-disputes/"+did;
        String messages="/disputes/"+did+"/messages";
        post(3,admin+"/resolution",NONE).expect(403);
        grant("errand:dispute:handle");
        get(3,"/admin/errand-disputes").expect(200);
        get(3,admin).expect(200);
        get(3,messages).expect(404);
        post(2,messages,"{\"content\":\"已送达\"}").expect(201);
        get(3,admin+"/messages?pageSize=1").expect(200);
        post(3,admin+"/resolution",NONE).expect(409);
        var updated=NONE.replace("Count\":1","Count\":2");
        var replies=race(()->post(3,admin+"/resolution",updated),()->post(3,admin+"/resolution",updated));
        assertThat(replies).extracting(Reply::status).containsExactlyInAnyOrder(200,409);
        post(1,messages,"{\"content\":\"再说\"}").expect(409);
        assertThat(count("errand_audit")).isOne();
        assertThat(count("dispute_handling_record")).isOne();
        assertThat(count("notification WHERE event_id LIKE 'dispute:%'")).isEqualTo(2);
    }

    @Test void resolutionRequiresEvidenceAndRollsBackOnAuditOrSecondNotificationFailure() throws Exception {
        var path=accepted();
        post(2,path+"/submit-completion","").expect(200);
        post(1,path+"/cancellations",CANCEL).expect(201);
        var did=post(1,path+"/disputes",OPEN).expect(201).field("id");
        post(2,path+"/disputes",OPEN).expect(200);
        String resolve="/admin/errand-disputes/"+did+"/resolution";
        grant("errand:dispute:handle");
        post(3,resolve,COMPLETE).expect(403);
        grant("errand:state:adjust");
        post(3,resolve,COMPLETE).expect(409);
        db.update("INSERT INTO errand_confirmation VALUES('internal-ref',?,1,3)",did);
        db.execute("ALTER TABLE errand_audit ADD CONSTRAINT fail_audit CHECK (operator_id<>3)");
        post(3,resolve,COMPLETE).expect(503);
        db.execute("ALTER TABLE errand_audit DROP CONSTRAINT fail_audit");
        db.execute("ALTER TABLE notification ADD CONSTRAINT fail_second CHECK (user_id<>2 OR event_id NOT LIKE 'dispute:%')");
        post(3,resolve,COMPLETE).expect(503);
        assertThat(count("notification WHERE event_id LIKE 'dispute:%'")).isZero();
        assertThat(count("errand_audit")).isZero();
        assertThat(count("dispute_handling_record")).isZero();
        assertThat(count("task_dispute WHERE status='PENDING'")).isOne();
        assertThat(count("cancellation_request WHERE status='PENDING'")).isOne();
        assertThat(count("errand_task WHERE version=3")).isOne();
        db.execute("ALTER TABLE notification DROP CONSTRAINT fail_second");
        assertThat(post(3,resolve,COMPLETE).expect(200).data.toString()).doesNotContain("internal-ref");
        assertThat(count("errand_task WHERE status='COMPLETED'")).isOne();
        assertThat(count("cancellation_request WHERE status='CLOSED'")).isOne();
    }
}
