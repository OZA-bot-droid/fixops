package com.fixops.member.service;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real product repair/scheduler, real PostgreSQL and Redis; no HTTP or application context. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthConsistencyIntegrationTest {
    private static final String PREFIX = "fixops:auth:active:";
    private static final String MISSING="ACTIVE_REDIS_MISSING", REVOKED="REVOKED_REDIS_ACTIVE",
        EXPIRED="EXPIRED_REDIS_ACTIVE", OWNER="REDIS_OWNER_MISMATCH";
    private String nonce;
    private DriverManagerDataSource ds;
    private JdbcTemplate db;
    private DataSourceTransactionManager tm;
    private LettuceConnectionFactory redisFactory;
    private StringRedisTemplate redis;
    private AuthConsistencyRepair repair;
    private long member;
    private final Set<UUID> ids = new LinkedHashSet<>();

    private String env(String name) {
        String val=System.getenv("FIXOPS_IT_"+name);
        if (val==null || val.isBlank()) throw new IllegalStateException("Run the isolated Python runner");
        return val;
    }
    private int port(String name) {
        int p=Integer.parseInt(env(name));
        if(p<1024 || p>65535 || p==5432 || p==6379) throw new IllegalStateException("Not an isolated port");
        return p;
    }
    private void guardDb() {
        assertEquals("fixops_it_"+nonce, db.queryForObject("SELECT current_database()",String.class));
        assertEquals(nonce,db.queryForObject("SELECT nonce FROM fixops_it_guard.marker",String.class));
    }
    private void guardRedis() {
        // Lettuce may need to reconnect after a deliberate container restart.
        RuntimeException last=null;
        for(int i=0;i<8;i++) {
            try {assertEquals(nonce,redis.opsForValue().get("fixops:it:guard"));return;}
            catch(RuntimeException ex) {last=ex;try {Thread.sleep(250);} catch(InterruptedException interrupted) {Thread.currentThread().interrupt();throw new IllegalStateException(interrupted);}}
        }
        throw new IllegalStateException("Isolated Redis unavailable",last);
    }
    private void connectRedis() {
        if(redisFactory!=null) redisFactory.destroy();
        RedisStandaloneConfiguration cfg=new RedisStandaloneConfiguration("127.0.0.1",port("REDIS_PORT"));
        cfg.setPassword(RedisPassword.of(env("REDIS_PASSWORD")));
        redisFactory=new LettuceConnectionFactory(cfg,LettuceClientConfiguration.builder().commandTimeout(Duration.ofSeconds(2)).build());
        redisFactory.afterPropertiesSet(); redisFactory.start();
        redis=new StringRedisTemplate(redisFactory);
        repair=new AuthConsistencyRepair(db,redis,tm);
    }
    @BeforeAll void setup() {
        nonce=env("NONCE");
        assertTrue(nonce.matches("[0-9a-f]{20}"));
        assertEquals("fixops-auth-it-"+nonce,env("PROJECT"));
        ds=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:"+port("PG_PORT")+"/fixops_it_"+nonce+"?connectTimeout=2&socketTimeout=5","fixops_it",env("PG_PASSWORD"));
        db=new JdbcTemplate(ds); db.setQueryTimeout(8);
        tm=new DataSourceTransactionManager(ds);
        guardDb(); connectRedis(); guardRedis();
        Flyway.configure().dataSource(ds).defaultSchema("public").schemas("public").locations("classpath:db/migration").load().migrate();
        assertEquals(1L,db.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE version='18' AND success",Long.class));
        member=db.queryForObject("INSERT INTO members(email,password_hash,display_name,email_verified) VALUES (?,?,?,true) RETURNING id",Long.class,"it-"+nonce+"@example.invalid","not-a-real-credential","Integration fixture");
    }
    @BeforeEach void verifyIsolation() { guardDb(); guardRedis(); }
    @AfterEach void clean() {
        guardDb(); guardRedis();
        for(UUID id:ids) {
            redis.delete(key(id));
            db.update("DELETE FROM auth_session_repair_audit WHERE session_id=?",id);
            db.update("DELETE FROM refresh_sessions WHERE auth_session_id=?",id);
            db.update("DELETE FROM auth_sessions WHERE id=?",id);
        }
        ids.clear();
        assertEquals(0L,db.queryForObject("SELECT count(*) FROM auth_sessions",Long.class));
        assertEquals(0L,db.queryForObject("SELECT count(*) FROM refresh_sessions",Long.class));
        assertEquals(0L,db.queryForObject("SELECT count(*) FROM auth_session_repair_audit",Long.class));
        try(var cursor=redis.scan(org.springframework.data.redis.core.ScanOptions.scanOptions().match(PREFIX+"*").build())) {assertFalse(cursor.hasNext());}
    }
    @AfterAll void close() { if(redisFactory!=null) redisFactory.destroy(); }

    private String key(UUID id) {return PREFIX+id;}
    private UUID seed(boolean revoked,int age,int remaining) {
        UUID id=UUID.randomUUID(); ids.add(id);
        db.update("""
            INSERT INTO auth_sessions(id,member_id,created_at,expires_at,revoked,revoked_at)
            VALUES (?,?,clock_timestamp()-(? * interval '1 second'),clock_timestamp()+(? * interval '1 second'),?,
                CASE WHEN ? THEN clock_timestamp() ELSE NULL END)
            """,id,member,age,remaining,revoked,revoked);
        addToken(id,revoked);
        return id;
    }
    private void addToken(UUID id, boolean revoked) {
        UUID token=UUID.randomUUID();
        db.update("""
            INSERT INTO refresh_sessions(id,member_id,token_hash,expires_at,revoked,auth_session_id)
            SELECT ?,member_id,?,expires_at,?,id FROM auth_sessions WHERE id=?
            """,token,token.toString().replace("-","").repeat(2),revoked,id);
    }
    private void activate(UUID id) { redis.opsForValue().set(key(id),Long.toString(member),Duration.ofSeconds(1800)); }
    private boolean revoked(UUID id) {return Boolean.TRUE.equals(db.queryForObject("SELECT revoked FROM auth_sessions WHERE id=?",Boolean.class,id));}
    private long openTokens(UUID id) {return db.queryForObject("SELECT count(*) FROM refresh_sessions WHERE auth_session_id=? AND NOT revoked",Long.class,id);}
    private long audits(UUID id) {return db.queryForObject("SELECT count(*) FROM auth_session_repair_audit WHERE session_id=?",Long.class,id);}
    private void assertRepaired(UUID id,String reason) {
        assertTrue(revoked(id)); assertFalse(Boolean.TRUE.equals(redis.hasKey(key(id)))); assertEquals(0L,openTokens(id));
        assertEquals(1L,audits(id)); assertEquals(reason,db.queryForObject("SELECT reason FROM auth_session_repair_audit WHERE session_id=?",String.class,id));
    }
    private AuthConsistencyScheduler scheduler(boolean enabled) {
        StaticListableBeanFactory f=new StaticListableBeanFactory();
        if(enabled) f.addBean("repair",repair);
        ObjectProvider<AuthConsistencyRepair> provider=f.getBeanProvider(AuthConsistencyRepair.class);
        return new AuthConsistencyScheduler(ds,redis,provider,20000,60000,10000,30000);
    }

    @Test void healthySessionNotRevoked() {
        UUID id=seed(false,120,1800);activate(id);
        assertFalse(repair.repair(id.toString(),MISSING));
        assertFalse(repair.repair(id.toString(),OWNER));
        assertFalse(revoked(id));assertEquals(1L,openTokens(id));assertEquals(0L,audits(id));guardRedis();
        assertEquals(Long.toString(member),redis.opsForValue().get(key(id)));
    }
    @Test void missingKeyClosesDbAndToken() {
        UUID id=seed(false,120,1800);assertTrue(repair.repair(id.toString(),MISSING));assertRepaired(id,MISSING);
    }
    @Test void revokedDbWithLiveKeyRemovesKeyAndStrayToken() {
        UUID id=seed(true,120,1800);addToken(id,false);activate(id);
        assertTrue(repair.repair(id.toString(),REVOKED));assertRepaired(id,REVOKED);
    }
    @Test void expiredDbWithLiveKeyClosesSession() {
        UUID id=seed(false,120,-60);activate(id);
        assertTrue(repair.repair(id.toString(),EXPIRED));assertRepaired(id,EXPIRED);
    }
    @Test void wrongOwnerClosesSession() {
        UUID id=seed(false,120,1800);redis.opsForValue().set(key(id),"-1",Duration.ofMinutes(30));
        assertTrue(repair.repair(id.toString(),OWNER));assertRepaired(id,OWNER);
    }
    @Test void newLoginGraceProtectsMissingKey() {
        UUID id=seed(false,0,1800);assertFalse(repair.repair(id.toString(),MISSING));
        assertFalse(revoked(id));assertEquals(1L,openTokens(id));assertEquals(0L,audits(id));
    }
    @Test void schedulerNeedsTwoObservationsAndOptIn() {
        UUID id=seed(false,120,1800);
        var disabled=scheduler(false);disabled.check();disabled.check();assertFalse(revoked(id));
        var enabled=scheduler(true);enabled.check();assertFalse(revoked(id));enabled.check();assertRepaired(id,MISSING);
        enabled.check();assertEquals(1L,audits(id));
    }
    @Test void schedulerRestartResetsObservationHistory() {
        UUID id=seed(false,120,1800);scheduler(true).check();assertFalse(revoked(id));
        var restarted=scheduler(true);restarted.check();assertFalse(revoked(id));restarted.check();assertRepaired(id,MISSING);
    }
    @Test void rollbackAfterRedisDeleteLeavesDbUnchangedThenRepairConverges() {
        UUID id=seed(false,120,1800);redis.opsForValue().set(key(id),"-1",Duration.ofMinutes(30));
        db.execute("CREATE FUNCTION it_fail_audit() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'integration-only failure'; END; $$");
        try {
            db.execute("CREATE TRIGGER it_fail_audit BEFORE INSERT ON auth_session_repair_audit FOR EACH ROW EXECUTE FUNCTION it_fail_audit()");
            assertThrows(RuntimeException.class,()->repair.repair(id.toString(),OWNER));
            assertFalse(revoked(id));assertEquals(1L,openTokens(id));assertEquals(0L,audits(id));
            assertFalse(Boolean.TRUE.equals(redis.hasKey(key(id))));
        } finally {
            db.execute("DROP TRIGGER IF EXISTS it_fail_audit ON auth_session_repair_audit");
            db.execute("DROP FUNCTION IF EXISTS it_fail_audit()");
        }
        var s=scheduler(true);s.check();assertFalse(revoked(id));s.check();assertRepaired(id,MISSING);
    }
    @Test void concurrentDuplicateRepairWritesOneAudit() throws Exception {
        UUID id=seed(false,120,1800);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var gate=new CountDownLatch(1);
            Callable<Boolean> task=()->{assertTrue(gate.await(3,TimeUnit.SECONDS));return repair.repair(id.toString(),MISSING);};
            var a=pool.submit(task);var b=pool.submit(task);gate.countDown();
            assertNotEquals(a.get(12,TimeUnit.SECONDS),b.get(12,TimeUnit.SECONDS));
        }
        assertRepaired(id,MISSING);
    }
    @Test void activationUnderSessionLockIsRecheckedBeforeRepair() throws Exception {
        UUID id=seed(false,120,1800);
        try(var pool=Executors.newSingleThreadExecutor()) {
            var started=new CountDownLatch(1);
            var tx=new TransactionTemplate(tm);tx.setTimeout(8);
            Future<Boolean> f=tx.execute(status->{
                db.queryForObject("SELECT id FROM auth_sessions WHERE id=? FOR UPDATE",UUID.class,id);
                var future=pool.submit(()->{started.countDown();return repair.repair(id.toString(),MISSING);});
                await(started);activate(id);return future;
            });
            assertNotNull(f);assertFalse(f.get(12,TimeUnit.SECONDS));
        }
        assertFalse(revoked(id));assertEquals(1L,openTokens(id));assertEquals(0L,audits(id));assertEquals(Long.toString(member),redis.opsForValue().get(key(id)));
    }
    @Test void rotationUnderSessionLockIsIncludedInSubsequentRevocation() throws Exception {
        // Models the AuthService row-lock/rotation protocol; does not call HTTP or AuthService.refresh.
        UUID id=seed(false,120,1800);
        try(var pool=Executors.newSingleThreadExecutor()) {
            var started=new CountDownLatch(1);var tx=new TransactionTemplate(tm);tx.setTimeout(8);
            Future<Boolean> f=tx.execute(status->{
                db.queryForObject("SELECT id FROM auth_sessions WHERE id=? FOR UPDATE",UUID.class,id);
                var future=pool.submit(()->{started.countDown();return repair.repair(id.toString(),MISSING);});
                await(started);db.update("UPDATE refresh_sessions SET revoked=true WHERE auth_session_id=?",id);addToken(id,false);return future;
            });
            assertNotNull(f);assertTrue(f.get(12,TimeUnit.SECONDS));
        }
        assertRepaired(id,MISSING);
    }
    private void await(CountDownLatch latch) {
        try {assertTrue(latch.await(3,TimeUnit.SECONDS));}
        catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IllegalStateException(ex);}
    }
    private void compose(String... action) throws Exception {
        assertEquals("fixops-auth-it-"+nonce,env("PROJECT"));
        var args=new ArrayList<>(List.of(env("DOCKER"),"compose","--env-file",env("COMPOSE_ENV"),"-f",env("COMPOSE_FILE"),"-p",env("PROJECT")));
        args.addAll(List.of(action));
        Process p=new ProcessBuilder(args).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        if(!p.waitFor(120,TimeUnit.SECONDS)) {p.destroyForcibly();throw new IllegalStateException("Isolated compose command timed out");}
        assertEquals(0,p.exitValue(),"Isolated compose command failed");
    }
    @Test void redisOutageBreaksObservationChainAndRepairFailsClosed() throws Exception {
        UUID id=seed(false,120,1800);var s=scheduler(true);s.check();assertFalse(revoked(id));
        guardDb();guardRedis();
        try {
            compose("stop","redis");
            assertThrows(RuntimeException.class,()->repair.repair(id.toString(),MISSING));
            s.check();assertFalse(revoked(id));assertEquals(1L,openTokens(id));assertEquals(0L,audits(id));
        } finally {compose("up","-d","--wait","--wait-timeout","90","redis");}
        guardRedis();
        s.check();assertFalse(revoked(id));s.check();assertRepaired(id,MISSING);
    }
    @Test void postgresOutageDoesNotDeleteRedisKey() throws Exception {
        UUID id=seed(false,120,1800);redis.opsForValue().set(key(id),"-1",Duration.ofMinutes(30));
        guardDb();guardRedis();
        try {
            compose("stop","postgres");
            assertThrows(RuntimeException.class,()->repair.repair(id.toString(),OWNER));
            assertEquals("-1",redis.opsForValue().get(key(id)));
        } finally {compose("up","-d","--wait","--wait-timeout","90","postgres");}
        guardDb();assertFalse(revoked(id));assertEquals(0L,audits(id));
        assertTrue(repair.repair(id.toString(),OWNER));assertRepaired(id,OWNER);
    }
    @Test void redisRestartDoesNotRestoreRepairedKey() throws Exception {
        UUID id=seed(false,120,1800);redis.opsForValue().set(key(id),"-1",Duration.ofMinutes(30));
        assertTrue(repair.repair(id.toString(),OWNER));assertRepaired(id,OWNER);guardDb();guardRedis();
        try {compose("stop","redis");} finally {compose("up","-d","--wait","--wait-timeout","90","redis");}
        guardRedis();assertRepaired(id,OWNER);
    }
}
