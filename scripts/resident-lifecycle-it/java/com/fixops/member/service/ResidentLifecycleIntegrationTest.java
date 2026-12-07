package com.fixops.member.service;

import com.fixops.member.security.RosterCrypto;
import com.fixops.member.repo.*;
import jakarta.persistence.EntityManagerFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.connection.*;
import org.springframework.data.redis.connection.lettuce.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.junit.jupiter.api.function.Executable;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import java.io.ByteArrayOutputStream;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real Flyway, PostgreSQL, JPA auth repositories, Redis, XLSX; AssetUnitClient is mocked. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ResidentLifecycleIntegrationTest {
    private JdbcTemplate db;
    private LocalContainerEntityManagerFactoryBean emfBean;
    private TransactionTemplate tx;
    private LettuceConnectionFactory redisFactory;
    private StringRedisTemplate redis;
    private AuthSessionCache cache;
    private AuthService auth;
    private RosterCrypto crypto;
    private AssetUnitClient asset;
    private DirectResidentApplicationService applications;
    private DirectResidentReviewService review;
    private ResidentExitService exit;
    private RosterService rosterService;
    private String nonce;
    private long admin,org,complex,member,adminMembership;
    private static final String PHONE="01012345678", NAME="Test Resident", B="101", U="1001";
    private static final long LOCATION=10001;
    private String env(String k){String s=System.getenv("FIXOPS_IT_"+k);if(s==null||s.isBlank())throw new IllegalStateException("Use isolated runner");return s;}
    private int port(String k){int p=Integer.parseInt(env(k));if(p<1024||p>65535||p==5432||p==6379)throw new IllegalStateException("Invalid isolated port");return p;}
    private void guard(){assertEquals("fixops_it_"+nonce,db.queryForObject("select current_database()",String.class));assertEquals(nonce,db.queryForObject("select nonce from fixops_it_guard.marker",String.class));assertEquals(nonce,redis.opsForValue().get("fixops:it:guard"));}
    @BeforeAll void setup(){
        nonce=env("NONCE");assertTrue(nonce.matches("[0-9a-f]{20}"));assertEquals("fixops-resident-it-"+nonce,env("PROJECT"));
        var ds=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:"+port("PG_PORT")+"/fixops_it_"+nonce+"?connectTimeout=2&socketTimeout=8","fixops_it",env("PG_PASSWORD"));
        db=new JdbcTemplate(ds);db.setQueryTimeout(10);
        var rc=new RedisStandaloneConfiguration("127.0.0.1",port("REDIS_PORT"));rc.setPassword(RedisPassword.of(env("REDIS_PASSWORD")));
        redisFactory=new LettuceConnectionFactory(rc,LettuceClientConfiguration.builder().commandTimeout(Duration.ofSeconds(2)).build());redisFactory.afterPropertiesSet();redisFactory.start();redis=new StringRedisTemplate(redisFactory);guard();
        Flyway.configure().dataSource(ds).defaultSchema("public").schemas("public").locations("classpath:db/migration").load().migrate();
        assertEquals(1L,count("select count(*) from flyway_schema_history where version='19' and success"));
        emfBean=new LocalContainerEntityManagerFactoryBean();emfBean.setDataSource(ds);emfBean.setPackagesToScan("com.fixops.member.model");emfBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());emfBean.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","validate"));emfBean.afterPropertiesSet();
        EntityManagerFactory emf=Objects.requireNonNull(emfBean.getObject());var tm=new JpaTransactionManager(emf);tm.setDataSource(ds);tm.afterPropertiesSet();tx=new TransactionTemplate(tm);tx.setTimeout(20);
        var factory=new JpaRepositoryFactory(SharedEntityManagerCreator.createSharedEntityManager(emf));
        cache=new AuthSessionCache(redis);
        auth=new AuthService(factory.getRepository(MemberRepository.class),factory.getRepository(OrganizationMemberRepository.class),factory.getRepository(RefreshSessionRepository.class),factory.getRepository(AuthSessionRepository.class),cache,mock(PasswordEncoder.class),mock(JwtEncoder.class),tx);
        byte[] a=new byte[32],b=new byte[32];new java.security.SecureRandom().nextBytes(a);new java.security.SecureRandom().nextBytes(b);crypto=new RosterCrypto(Base64.getEncoder().encodeToString(a),Base64.getEncoder().encodeToString(b));
    }
    @AfterAll void close(){if(emfBean!=null)emfBean.destroy();if(redisFactory!=null)redisFactory.destroy();}
    private <T>T inTx(Supplier<T> fn){return tx.execute(s->fn.get());}
    private long id(String sql,Object... args){return Objects.requireNonNull(db.queryForObject(sql,Long.class,args));}
    private long count(String sql,Object... args){return id(sql,args);}
    private String str(String sql,Object... args){return db.queryForObject(sql,String.class,args);}
    private long num(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
    private long person(){return id("insert into members(email,password_hash,display_name,email_verified) values (?,?,?,true) returning id",UUID.randomUUID()+"@example.invalid","not-a-credential","Fixture");}
    private long newComplex(){return id("insert into apartment_complexes(display_name,road_address,verification_status) values (?,?,'VERIFIED') returning id","IT "+UUID.randomUUID(),"Fixture address");}
    private long membership(long who,long organization,String role){return id("insert into organization_members(member_id,organization_id,role,status) values (?,?,?,'ACTIVE') returning id",who,organization,role);}
    private void grant(long om,long c,String role){db.update("insert into member_complex_access(organization_member_id,complex_id,access_scope,status) values (?,?,?,'ACTIVE')",om,c,role);}
    @BeforeEach void fixture(){guard();admin=person();member=person();org=id("insert into organizations(applicant_id,name,kind,status) values (?,?,'BUILDING','ACTIVE') returning id",admin,"IT organization");complex=newComplex();db.update("insert into complex_managements(complex_id,organization_id,status,requested_by,started_at) values (?,?,'ACTIVE',?,now())",complex,org,admin);adminMembership=membership(admin,org,"ADMIN");grant(adminMembership,complex,"ADMIN");
        asset=mock(AssetUnitClient.class);when(asset.directUnits(org,complex)).thenReturn(List.of(new AssetUnitClient.DirectUnit(LOCATION,B,U)));when(asset.resolve(org,complex,B,U)).thenReturn(Optional.of(LOCATION));
        applications=new DirectResidentApplicationService(db,asset);review=new DirectResidentReviewService(db,asset,crypto,auth);exit=new ResidentExitService(db,auth);rosterService=new RosterService(db,new RosterWorkbook(),crypto,auth);
    }
    private long apply(long who){return num(inTx(()->applications.apply(who,complex,LOCATION,B,U)),"id");}
    private Map<String,Object> decide(long request,boolean approve,String name,String phone){return inTx(()->review.decide(admin,org,complex,request,approve,approve,name,phone));}
    private long approve(long who,String name,String phone){long req=apply(who);assertEquals("APPROVED",decide(req,true,name,phone).get("status"));return entry(phone);}
    private long roster(){return id("select id from resident_rosters where organization_id=? and complex_id=?",org,complex);}
    private long entry(String phone){long r=roster();return id("select id from roster_entries where roster_id=? and building_no=? and unit_no=? and contact_lookup_hmac=?",r,B,U,crypto.lookup(r,phone));}
    private long seedRoster(){return id("insert into resident_rosters(organization_id,complex_id) values (?,?) returning id",org,complex);}
    private long seedEntry(long r,String name,String phone,String status){return id("insert into roster_entries(roster_id,building_no,unit_no,name,contact_ciphertext,contact_lookup_hmac,status) values (?,?,?,?,?,?,?) returning id",r,B,U,name,crypto.encrypt(r,phone),crypto.lookup(r,phone),status);}
    private long link(long entry){return id("select id from resident_units where roster_entry_id=? and status='ACTIVE'",entry);}
    private String state(long request){return str("select status from direct_resident_applications where id=?",request);}
    private String entryState(long entry){return str("select status from roster_entries where id=?",entry);}
    private long active(long who,long c){return count("select count(*) from member_complex_access a join organization_members m on m.id=a.organization_member_id where m.member_id=? and m.organization_id=? and a.complex_id=? and a.status='ACTIVE' and a.access_scope='RESIDENT'",who,org,c);}
    private long noRoster(){return count("select count(*) from resident_rosters where complex_id=? and organization_id=?",complex,org);}
    private long om(long who){return id("select id from organization_members where member_id=? and organization_id=?",who,org);}
    private void fail(int code,Executable e){assertEquals(code,assertThrows(ResponseStatusException.class,e).getStatusCode().value());}
    private void exit(long entry,Long link,String action){inTx(()->exit.exit(admin,org,complex,entry,link,action,true));}
    private UUID session(long who){UUID sid=UUID.randomUUID(),rt=UUID.randomUUID();db.update("insert into auth_sessions(id,member_id,expires_at) values (?,?,now()+interval '30 minutes')",sid,who);db.update("insert into refresh_sessions(id,member_id,token_hash,expires_at,auth_session_id) values (?,?,?,now()+interval '30 minutes',?)",rt,who,rt.toString().replace("-", "").repeat(2),sid);cache.activate(sid,who,Instant.now().plusSeconds(1800));return sid;}
    private void revoked(UUID sid,long who){assertFalse(cache.isActive(sid,who));assertEquals(Boolean.TRUE,db.queryForObject("select revoked from auth_sessions where id=?",Boolean.class,sid));assertEquals(0L,count("select count(*) from refresh_sessions where auth_session_id=? and not revoked",sid));}
    private MockMultipartFile xlsx(String... values)throws Exception{try(var wb=new XSSFWorkbook();var out=new ByteArrayOutputStream()){var sheet=wb.createSheet();var h=sheet.createRow(0);String[] headers={"동","호","성명","연락처","입주상태"};for(int i=0;i<headers.length;i++)h.createCell(i).setCellValue(headers[i]);for(int r=0;r<values.length/5;r++){var row=sheet.createRow(r+1);for(int c=0;c<5;c++)row.createCell(c).setCellValue(values[r*5+c]);}wb.write(out);return new MockMultipartFile("file","it.xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",out.toByteArray());}}
    private long upload(String mode,MockMultipartFile f){return num(inTx(()->rosterService.upload(admin,complex,mode,f)),"id");}
    private void commit(long job,boolean ack){assertEquals("COMPLETE",inTx(()->rosterService.commit(admin,complex,job,ack)).get("status"));}
    @Test void directApplyWithoutRoster(){long req=apply(member);assertEquals("PENDING_REVIEW",state(req));assertEquals(0,noRoster());assertEquals(1,inTx(()->applications.mine(member,0,20)).size());}
    @Test void pendingHasNoGrant(){apply(member);assertEquals(0,active(member,complex));assertEquals(0,count("select count(*) from organization_members where member_id=? and organization_id=?",member,org));}
    @Test void approveCreatesRosterAndLink(){long e=approve(member,NAME,PHONE);assertEquals("ACTIVE",entryState(e));assertTrue(link(e)>0);assertEquals(1,active(member,complex));assertEquals(1,count("select version from resident_rosters where id=?",roster()));}
    @Test void rejectionDoesNotCreateGrant(){long req=apply(member);assertEquals("REJECTED",decide(req,false,null,null).get("status"));assertEquals(0,noRoster());assertEquals(0,active(member,complex));}
    @Test void reuseExistingEntry(){long e=seedEntry(seedRoster(),NAME,PHONE,"ACTIVE");assertEquals(e,approve(member,NAME,PHONE));assertEquals(1,count("select count(*) from roster_entries where roster_id=?",roster()));assertEquals(1,count("select count(*) from audit_logs where organization_id=? and operation='DIRECT_RESIDENT_REUSE'",org));}
    @Test void nameMismatchBlocksReuse(){long e=seedEntry(seedRoster(),"Other name",PHONE,"ACTIVE");long req=apply(member);fail(409,()->decide(req,true,NAME,PHONE));assertEquals("Other name",str("select name from roster_entries where id=?",e));assertEquals("PENDING_REVIEW",state(req));assertEquals(0,active(member,complex));}
    @Test void duplicateApplication(){apply(member);fail(409,()->apply(member));assertEquals(1,count("select count(*) from direct_resident_applications where member_id=? and complex_id=?",member,complex));}
    @Test void concurrentApproval() throws Exception {long req=apply(member);try(var pool=Executors.newFixedThreadPool(2)){var start=new CountDownLatch(1);Callable<Integer> worker=()->{start.await();try{decide(req,true,NAME,PHONE);return 200;}catch(ResponseStatusException ex){return ex.getStatusCode().value();}};var a=pool.submit(worker);var b=pool.submit(worker);start.countDown();assertEquals(List.of(200,409),java.util.stream.Stream.of(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS)).sorted().toList());}assertEquals(1,active(member,complex));assertEquals(1,count("select count(*) from roster_entries where roster_id=?",roster()));}
    @Test void unauthorizedReview(){long req=apply(member);long outsider=person();long otherOrg=id("insert into organizations(applicant_id,name,kind,status) values (?,?,'BUILDING','ACTIVE') returning id",outsider,"Other org");long otherComplex=newComplex();db.update("insert into complex_managements(complex_id,organization_id,status,requested_by,started_at) values (?,?,'ACTIVE',?,now())",otherComplex,otherOrg,outsider);grant(membership(outsider,otherOrg,"ADMIN"),otherComplex,"ADMIN");fail(403,()->inTx(()->review.decide(outsider,org,complex,req,true,true,NAME,PHONE)));assertEquals("PENDING_REVIEW",state(req));}
    @Test void assetUnavailableRollsBack(){long req=apply(member);when(asset.resolve(org,complex,B,U)).thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"DEPENDENCY_UNAVAILABLE"));fail(503,()->decide(req,true,NAME,PHONE));assertEquals("PENDING_REVIEW",state(req));assertEquals(0,noRoster());assertEquals(0,active(member,complex));}
    @Test void changedLocationBlocks(){long req=apply(member);when(asset.resolve(org,complex,B,U)).thenReturn(Optional.of(LOCATION+1));fail(409,()->decide(req,true,NAME,PHONE));assertEquals(0,noRoster());}
    @Test void fullImportMissingPreservesLink()throws Exception{long e=approve(member,NAME,PHONE),l=link(e);long job=upload("FULL",xlsx(B,"2001","Other","01012345679","ACTIVE"));fail(409,()->commit(job,false));commit(job,true);assertEquals(l,link(e));assertEquals(1,active(member,complex));}
    @Test void rosterVersionConflict()throws Exception{long e=approve(member,NAME,PHONE);long job=upload("PARTIAL",xlsx(B,U,NAME,PHONE,"ACTIVE"));exit(e,link(e),"DISCONNECT");fail(409,()->commit(job,true));assertEquals("PREVIEW",str("select status from roster_import_jobs where id=?",job));}
    @Test void explicitWorkbookMoveOut()throws Exception{long e=approve(member,NAME,PHONE);commit(upload("PARTIAL",xlsx(B,U,NAME,PHONE,"MOVED_OUT")),true);assertEquals("MOVED_OUT",entryState(e));assertEquals(0,active(member,complex));assertEquals(0,count("select count(*) from resident_units where roster_entry_id=? and status='ACTIVE'",e));}
    @Test void disconnectKeepsRoster(){long e=approve(member,NAME,PHONE);exit(e,link(e),"DISCONNECT");assertEquals("ACTIVE",entryState(e));assertEquals(0,active(member,complex));}
    @Test void familyMemberUnaffected(){long e=approve(member,NAME,PHONE);long family=person(),other=approve(family,"Family","01012345679");UUID sid=session(family);exit(e,link(e),"MOVE_OUT");assertEquals("ACTIVE",entryState(other));assertEquals(1,active(family,complex));assertTrue(cache.isActive(sid,family));}
    @Test void otherActiveUnitAndComplexRemain(){long e=approve(member,NAME,PHONE),m=om(member);long other=seedEntry(roster(),"Other unit","01012345679","ACTIVE");db.update("update roster_entries set unit_no='2001',location_id=? where id=?",LOCATION+1,other);db.update("insert into resident_units(organization_member_id,roster_entry_id,complex_id,location_id,status) values (?,?,?,?,'ACTIVE')",m,other,complex,LOCATION+1);long c2=newComplex();grant(m,c2,"RESIDENT");exit(e,link(e),"MOVE_OUT");assertEquals(1,active(member,complex));assertEquals(1,active(member,c2));assertTrue(link(other)>0);}
    @Test void finalUnitRevokesOnlyResidentGrant(){long e=approve(member,NAME,PHONE),m=om(member);long c2=newComplex();grant(m,c2,"RESIDENT");exit(e,link(e),"MOVE_OUT");assertEquals(0,active(member,complex));assertEquals(1,active(member,c2));assertEquals("ACTIVE",str("select status from organization_members where id=?",m));}
    @Test void credentialsAndPendingInvalidated(){long r=seedRoster(),e=seedEntry(r,NAME,PHONE,"ACTIVE");long code=id("insert into resident_registration_codes(roster_entry_id,organization_id,complex_id,code_hash,issued_by,expires_at) values (?,?,?,?,?,now()+interval '1 hour') returning id",e,org,complex,"a".repeat(64),admin);UUID v=UUID.randomUUID();db.update("insert into verification_challenges(id,member_id,purpose,destination_key,code_hash,expires_at) values (?,?,'RESIDENT',?,?,now()+interval '5 minutes')",v,member,"b".repeat(64),"c".repeat(64));long req=id("insert into resident_enrollments(member_id,organization_id,complex_id,roster_id,building_no,unit_no,contact_lookup_hmac,challenge_id,status) values (?,?,?,?,?,?,?,?,'PENDING_VERIFICATION') returning id",member,org,complex,r,B,U,crypto.lookup(r,PHONE),v);exit(e,null,"MOVE_OUT");assertEquals("REJECTED",str("select status from resident_enrollments where id=?",req));assertEquals(1,count("select count(*) from verification_challenges where id=? and consumed_at is not null",v));assertEquals(1,count("select count(*) from resident_registration_codes where id=? and revoked_at is not null",code));}
    @Test void approvalAndExitRevokeRealSessions(){UUID before=session(member);long e=approve(member,NAME,PHONE);revoked(before,member);UUID after=session(member),unrelated=session(admin);exit(e,link(e),"MOVE_OUT");revoked(after,member);assertTrue(cache.isActive(unrelated,admin));}
    @Test void linkedNameChangeImportBlocked()throws Exception{long e=approve(member,NAME,PHONE);long job=upload("PARTIAL",xlsx(B,U,"Changed",PHONE,"ACTIVE"));fail(409,()->commit(job,true));assertEquals(NAME,str("select name from roster_entries where id=?",e));assertEquals(1,active(member,complex));}
    @Test void exactFullImportKeepsExistingLink()throws Exception{long e=approve(member,NAME,PHONE),l=link(e);commit(upload("FULL",xlsx(B,U,NAME,PHONE,"ACTIVE")),true);assertEquals(l,link(e));assertEquals(1,active(member,complex));assertEquals(1,count("select count(*) from roster_entries where roster_id=?",roster()));}
    @Test void lateGrantConflictRollsBackRosterAndApplication(){long m=membership(member,org,"USER");db.update("insert into member_complex_access(organization_member_id,complex_id,access_scope,status) values (?,?,'TECHNICIAN','REVOKED')",m,complex);long req=apply(member);UUID sid=session(member);fail(409,()->decide(req,true,NAME,PHONE));assertEquals(0,noRoster());assertEquals(0,count("select count(*) from resident_units where organization_member_id=?",m));assertEquals("PENDING_REVIEW",state(req));assertTrue(cache.isActive(sid,member));assertEquals("TECHNICIAN",str("select access_scope from member_complex_access where organization_member_id=? and complex_id=?",m,complex));}
    @Test void legacyCodeApprovalSupersedesDirectRequest(){long e=seedEntry(seedRoster(),NAME,PHONE,"ACTIVE");long req=apply(member);var legacy=new ResidentEnrollmentService(db,mock(VerificationService.class),crypto,asset,auth);byte[] key=new byte[32];new java.security.SecureRandom().nextBytes(key);ReflectionTestUtils.setField(legacy,"registrationSecret",Base64.getEncoder().encodeToString(key));String code=(String)inTx(()->legacy.issueRegistrationCode(admin,complex,e)).get("code");assertEquals("APPROVED",inTx(()->legacy.redeemRegistrationCode(member,complex,code)).get("status"));assertEquals("REJECTED",state(req));assertEquals(1,active(member,complex));assertEquals(1,count("select count(*) from audit_logs where organization_id=? and operation='DIRECT_RESIDENT_SUPERSEDED'",org));}
}
