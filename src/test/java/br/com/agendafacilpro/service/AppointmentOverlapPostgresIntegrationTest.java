package br.com.agendafacilpro.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.web.context.WebApplicationContext;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.mock.web.MockHttpSession;
import jakarta.servlet.Filter;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import br.com.agendafacilpro.domain.AppointmentStatus;
import br.com.agendafacilpro.domain.Establishment;
import br.com.agendafacilpro.repo.EstablishmentRepo;
import br.com.agendafacilpro.web.BookingReviews;
import br.com.agendafacilpro.web.form.PublicBookingForm;

@SpringBootTest
@ActiveProfiles("dev")
@Testcontainers
class AppointmentOverlapPostgresIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedBookingClock {
        @Bean
        @Primary
        Clock bookingBlockTestClock() {
            return Clock.fixed(Instant.parse("2035-01-09T13:00:00Z"), ZoneId.of("America/Sao_Paulo"));
        }
    }

    private static final AtomicInteger SEQUENCE = new AtomicInteger();
    private static final LocalDateTime NINE = LocalDateTime.of(2035, 1, 10, 9, 0);

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private AppointmentService appointmentService;

    @Autowired
    private EstablishmentRepo establishments;

    @Autowired
    private Clock clock;

    @Test
    void concurrentBookingsForSameProfessionalAndPeriodHaveExactlyOneWinner() throws Exception {
        BookingData data = bookingData();
        CyclicBarrier afterPrecheck = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Callable<Boolean> booking = () -> concurrentInsert(data, NINE, NINE.plusHours(1), afterPrecheck);
            Future<Boolean> first = executor.submit(booking);
            Future<Boolean> second = executor.submit(booking);

            assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
            assertThat(blockingCount(data, NINE, NINE.plusHours(1))).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void adjacentAppointmentsAreAllowed() {
        BookingData data = bookingData();

        insertAppointment(data, AppointmentStatus.CONFIRMED, NINE, NINE.plusHours(1), LocalDateTime.now());
        insertAppointment(data, AppointmentStatus.CONFIRMED, NINE.plusHours(1), NINE.plusHours(2), LocalDateTime.now());

        assertThat(blockingCount(data, NINE, NINE.plusHours(2))).isEqualTo(2);
    }

    @Test
    void partialOverlapIsRejected() {
        BookingData data = bookingData();
        insertAppointment(data, AppointmentStatus.CONFIRMED, NINE, NINE.plusHours(1), LocalDateTime.now());

        assertOverlapViolation(() -> insertAppointment(
                data,
                AppointmentStatus.CONFIRMED,
                NINE.plusMinutes(30),
                NINE.plusMinutes(90),
                LocalDateTime.now()
        ));
    }

    @Test
    void differentDurationsThatOverlapAreRejected() {
        BookingData data = bookingData();
        insertAppointment(data, AppointmentStatus.CONFIRMED, NINE, NINE.plusMinutes(30), LocalDateTime.now());

        assertOverlapViolation(() -> insertAppointment(
                data,
                AppointmentStatus.CONFIRMED,
                NINE.minusMinutes(30),
                NINE.plusMinutes(30),
                LocalDateTime.now()
        ));
    }

    @Test
    void differentProfessionalsCanBeBookedAtTheSameTime() {
        BookingData first = bookingData();
        BookingData second = first.withProfessional(insertProfessional(first.establishmentId()));

        insertAppointment(first, AppointmentStatus.CONFIRMED, NINE, NINE.plusHours(1), LocalDateTime.now());
        insertAppointment(second, AppointmentStatus.CONFIRMED, NINE, NINE.plusHours(1), LocalDateTime.now());

        assertThat(blockingCount(first.establishmentId(), NINE, NINE.plusHours(1))).isEqualTo(2);
    }

    @Test
    void differentTenantsDoNotInterfere() {
        BookingData first = bookingData();
        BookingData second = bookingData();

        insertAppointment(first, AppointmentStatus.CONFIRMED, NINE, NINE.plusHours(1), LocalDateTime.now());
        insertAppointment(second, AppointmentStatus.CONFIRMED, NINE, NINE.plusHours(1), LocalDateTime.now());

        assertThat(blockingCount(first, NINE, NINE.plusHours(1))).isEqualTo(1);
        assertThat(blockingCount(second, NINE, NINE.plusHours(1))).isEqualTo(1);
    }

    @Test
    void confirmedAppointmentBlocksTheWholePeriod() {
        BookingData data = bookingData();
        insertAppointment(data, AppointmentStatus.CONFIRMED, NINE, NINE.plusHours(2), LocalDateTime.now());

        assertOverlapViolation(() -> insertAppointment(
                data,
                AppointmentStatus.CONFIRMED,
                NINE.plusMinutes(30),
                NINE.plusHours(1),
                LocalDateTime.now()
        ));
    }

    @Test
    void validPendingApprovalBlocksThePeriod() {
        BookingData data = bookingData();
        insertAppointment(data, AppointmentStatus.PENDING_APPROVAL, NINE, NINE.plusHours(1), LocalDateTime.now());

        assertOverlapViolation(() -> insertAppointment(
                data,
                AppointmentStatus.CONFIRMED,
                NINE,
                NINE.plusHours(1),
                LocalDateTime.now()
        ));
    }

    @Test
    void nonBlockingStatusesDoNotPreventANewBooking() {
        for (AppointmentStatus status : List.of(
                AppointmentStatus.CANCELLED,
                AppointmentStatus.COMPLETED,
                AppointmentStatus.NO_SHOW,
                AppointmentStatus.EXPIRED
        )) {
            BookingData data = bookingData();
            insertAppointment(data, status, NINE, NINE.plusHours(1), LocalDateTime.now());
            insertAppointment(data, AppointmentStatus.CONFIRMED, NINE, NINE.plusHours(1), LocalDateTime.now());

            assertThat(blockingCount(data, NINE, NINE.plusHours(1))).isEqualTo(1);
        }
    }

    @Test
    void expiredPendingIsPersistedBeforeTheReplacementBooking() {
        BookingData data = bookingData();
        long pendingId = insertAppointment(
                data,
                AppointmentStatus.PENDING_APPROVAL,
                NINE,
                NINE.plusHours(1),
                LocalDateTime.now().minusHours(2)
        );

        appointmentService.expire(data.establishmentId());

        assertThat(status(pendingId)).isEqualTo(AppointmentStatus.EXPIRED.name());
        insertAppointment(data, AppointmentStatus.CONFIRMED, NINE, NINE.plusHours(1), LocalDateTime.now());
        assertThat(blockingCount(data, NINE, NINE.plusHours(1))).isEqualTo(1);
    }

    @Test
    void migrationRefusesExistingOverlapsWithoutChangingAppointments() {
        String schema = "preflight_" + SEQUENCE.incrementAndGet();
        try {
            Flyway.configure()
                    .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                    .schemas(schema)
                    .defaultSchema(schema)
                    .target(MigrationVersion.fromVersion("7"))
                    .load()
                    .migrate();

            jdbc.update("""
                    INSERT INTO %s.appointments(
                        establishment_id, customer_id, service_item_id, professional_id,
                        start_at, end_at, status, public_token, created_at, updated_at
                    ) VALUES
                        (1, 1, 1, 1, ?, ?, 'CONFIRMED', ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
                        (1, 2, 1, 1, ?, ?, 'PENDING_APPROVAL', ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                    """.formatted(schema), NINE, NINE.plusHours(1), token(), NINE.plusMinutes(30), NINE.plusMinutes(90), token());

            assertThatThrownBy(() -> Flyway.configure()
                    .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                    .schemas(schema)
                    .defaultSchema(schema)
                    .load()
                    .migrate())
                    .hasMessageContaining("overlapping blocking appointments exist");

            Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM " + schema + ".appointments", Integer.class);
            assertThat(count).isEqualTo(7);
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    private boolean concurrentInsert(BookingData data, LocalDateTime start, LocalDateTime end, CyclicBarrier barrier) {
        try {
            Boolean inserted = new TransactionTemplate(transactionManager).execute(status -> {
                assertThat(blockingCount(data, start, end)).isZero();
                await(barrier);
                insertAppointment(data, AppointmentStatus.CONFIRMED, start, end, LocalDateTime.now());
                return true;
            });
            return Boolean.TRUE.equals(inserted);
        } catch (DataAccessException ex) {
            assertSqlState(ex, "23P01");
            return false;
        }
    }

    @Test
    void activeBlockAndPublicBookingForTheSameIntervalHaveExactlyOneWinner() throws Exception {
        BookingData data = bookingData();
        Establishment establishment = establishment(data);
        enableBooking(data);
        CyclicBarrier startTogether = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> booking = executor.submit(() -> trySchedule(startTogether, () ->
                    appointmentService.create(establishment, data.serviceId(), data.professionalId(), NINE.toLocalDate(),
                            NINE.toLocalTime(), "Cliente Teste", "17987654321", "127.0.0.1", "")));
            Future<Boolean> block = executor.submit(() -> trySchedule(startTogether, () ->
                    appointmentService.createTimeBlock(establishment, null, "Pausa", null, NINE, NINE.plusHours(1))));

            assertThat(List.of(booking.get(20, TimeUnit.SECONDS), block.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
            assertThat(blockingCount(data, NINE, NINE.plusHours(1)) + activeBlocks(data)).isEqualTo(1);
            // With the identical fixture, an adjacent interval must still be bookable.
            assertThat(appointmentService.create(establishment, data.serviceId(), data.professionalId(),
                    NINE.toLocalDate(), NINE.plusHours(1).toLocalTime(), "Cliente Teste",
                    "17987654322", "127.0.0.1", "").getId()).isNotNull();
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void blockScopeAllowsOtherProfessionalAndAdjacentIntervalsButRejectsGlobalOverlap() {
        BookingData data = bookingData();
        Establishment establishment = establishment(data);
        long otherProfessional = insertProfessional(data.establishmentId());
        insertAppointment(data, AppointmentStatus.CONFIRMED, NINE, NINE.plusHours(1), NINE.minusDays(1));

        assertThatThrownBy(() -> appointmentService.createTimeBlock(establishment, null, "Global", null, NINE, NINE.plusHours(1)))
                .isInstanceOf(StateConflictException.class);
        assertThatThrownBy(() -> appointmentService.createTimeBlock(establishment, data.professionalId(), "Profissional", null, NINE, NINE.plusHours(1)))
                .isInstanceOf(StateConflictException.class);
        appointmentService.createTimeBlock(establishment, otherProfessional, "Outra cadeira", null, NINE, NINE.plusHours(1));
        appointmentService.createTimeBlock(establishment, null, "Antes", null, NINE.minusHours(1), NINE);
        appointmentService.createTimeBlock(establishment, data.professionalId(), "Depois", null, NINE.plusHours(1), NINE.plusHours(2));
        assertThat(activeBlocks(data)).isEqualTo(3);
    }

    @Test
    void reactivationRejectsLivePendingButExpiredPendingDoesNotProtectTheInterval() {
        BookingData data = bookingData();
        Establishment establishment = establishment(data);
        var block = appointmentService.createTimeBlock(establishment, data.professionalId(), "Pausa", null, NINE, NINE.plusHours(1));
        assertThat(appointmentService.toggleTimeBlock(block.getId(), data.establishmentId())).isFalse();

        LocalDateTime now = LocalDateTime.now(clock);
        long pendingId = insertAppointment(data, AppointmentStatus.PENDING_APPROVAL, NINE, NINE.plusHours(1), now);
        assertThatThrownBy(() -> appointmentService.toggleTimeBlock(block.getId(), data.establishmentId()))
                .isInstanceOf(StateConflictException.class);
        assertThat(activeBlocks(data)).isZero();
        assertThat(status(pendingId)).isEqualTo(AppointmentStatus.PENDING_APPROVAL.name());

        jdbc.update("update appointments set created_at = ? where id = ?", now.minusMinutes(6), pendingId);
        assertThat(appointmentService.toggleTimeBlock(block.getId(), data.establishmentId())).isTrue();
        assertThat(activeBlocks(data)).isEqualTo(1);
        assertThat(status(pendingId)).isEqualTo(AppointmentStatus.EXPIRED.name());
        jdbc.update("update establishment_settings set pending_expiration_minutes = 60 where establishment_id = ?",
                data.establishmentId());
        assertThatThrownBy(() -> appointmentService.approve(pendingId, data.establishmentId()))
                .isInstanceOf(StateConflictException.class)
                .hasMessageContaining("não está pendente");
        assertThat(status(pendingId)).isEqualTo(AppointmentStatus.EXPIRED.name());
    }

    @Test
    void pendingExpiresAtItsExactStartBeforeBlockIsCreated() {
        BookingData data = bookingData();
        LocalDateTime now = LocalDateTime.now(clock);
        long pending = insertAppointment(data, AppointmentStatus.PENDING_APPROVAL, now, now.plusHours(1), now.minusMinutes(1));

        appointmentService.createTimeBlock(establishment(data), null, "Pausa", null, now, now.plusHours(1));

        assertThat(status(pending)).isEqualTo(AppointmentStatus.EXPIRED.name());
        assertThat(activeBlocks(data)).isEqualTo(1);
    }

    private boolean trySchedule(CyclicBarrier barrier, Runnable mutation) {
        await(barrier);
        try {
            mutation.run();
            return true;
        } catch (BusinessException conflict) {
            assertThat(conflict.publicMessage()).containsAnyOf("não está disponível para este serviço", "agendamento nesse intervalo");
            return false;
        }
    }

    private Establishment establishment(BookingData data) {
        return establishments.findById(data.establishmentId()).orElseThrow();
    }

    private void enableBooking(BookingData data) {
        jdbc.update("insert into professional_services(professional_id, service_item_id) values (?, ?)",
                data.professionalId(), data.serviceId());
        jdbc.update("""
                insert into establishment_business_hours(establishment_id, day_of_week, is_open, opening_time, closing_time)
                values (?, ?, true, time '08:00', time '18:00')
                """, data.establishmentId(), NINE.getDayOfWeek().name());
    }

    private int activeBlocks(BookingData data) {
        return jdbc.queryForObject("select count(*) from time_blocks where establishment_id = ? and active",
                Integer.class, data.establishmentId());
    }

    @Autowired
    private WebApplicationContext context;

    private int confirm(BookingData data, String phone, String website, int offset) throws Exception {
        return confirm(data, phone, website, offset, null);
    }

    private int confirm(BookingData data, String phone, String website, int offset, String forwardedFor) throws Exception {
        return confirm(data, phone, website, offset, forwardedFor, null);
    }

    private int confirm(BookingData data, String phone, String website, int offset, String forwardedFor,
                        MockHttpSession reusedSession) throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
        var loginRequest = MockMvcRequestBuilders.get("/login");
        if (reusedSession != null) loginRequest.session(reusedSession);
        var page = mvc.perform(loginRequest).andReturn();
        var csrf = (CsrfToken) page.getRequest().getAttribute("_csrf");
        String token = csrf.getToken();
        var session = (MockHttpSession) page.getRequest().getSession();
        var form = new PublicBookingForm(data.serviceId(), data.professionalId(), NINE.toLocalDate(),
                NINE.plusHours(offset).toLocalTime(), "Cliente Teste", phone, website);
        String nonce = BookingReviews.issue(session, data.establishmentId(), form, clock.instant());
        var request = MockMvcRequestBuilders.post("/agenda/{slug}/confirmar", establishment(data).getSlug())
                .param("reviewNonce", nonce)
                .session((MockHttpSession) page.getRequest().getSession())
                .param(csrf.getParameterName(), token)
                .param("serviceId", "" + data.serviceId()).param("professionalId", "" + data.professionalId())
                .param("date", NINE.toLocalDate().toString()).param("time", NINE.plusHours(offset).toLocalTime().toString())
                .param("customerName", "Cliente Teste").param("customerPhone", phone).param("website", website);
        if (forwardedFor != null) request.header("X-Forwarded-For", forwardedFor);
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }

    private int attempts(BookingData data) {
        return jdbc.queryForObject("select count(*) from booking_attempts where establishment_id=?", Integer.class, data.establishmentId());
    }

    @Test
    void publicAttemptAccounting() throws Exception {
        var a = bookingData();
        enableBooking(a);
        assertThat(confirm(a, "17987654321", "teste", 0)).isEqualTo(400);
        assertThat(attempts(a)).isOne();
        assertThat(confirm(a, "17987654321", "", 0)).isEqualTo(302);
        assertThat(jdbc.queryForObject("select status from appointments where establishment_id=?", String.class,a.establishmentId())).isEqualTo("PENDING_APPROVAL");
        assertThat(confirm(a, "17987654321", "", 0)).isEqualTo(400);
        assertThat(attempts(a)).isEqualTo(3);
    }

    @Test
    void limitsAndIsolation() throws Exception {
        var a = bookingData();
        var b = bookingData();
        enableBooking(a);
        enableBooking(b);
        jdbc.update("update establishment_settings set max_attempts_per_phone_hour=1,max_attempts_per_ip_hour=3 where establishment_id=?", a.establishmentId());
        assertThat(confirm(a, "17987654321", "", 0)).isEqualTo(302);
        assertThat(confirm(a, "17987654321", "", 1)).isEqualTo(400);
        assertThat(confirm(a, "17987654322", "", 1)).isEqualTo(302);
        assertThat(confirm(a, "17987654323", "", 2)).isEqualTo(400);
        assertThat(confirm(b, "17987654321", "", 0)).isEqualTo(302);
        jdbc.update("update booking_attempts set created_at=current_timestamp - interval '61 minutes' where establishment_id=?", a.establishmentId());
        assertThat(confirm(a, "17987654321", "", 2)).isEqualTo(302);
    }

    @Test
    void unknownIpSkipsSharedLoopbackBucketButKeepsPhoneSessionTenantAndApprovalControls() throws Exception {
        var firstTenant = bookingData();
        var secondTenant = bookingData();
        enableBooking(firstTenant);
        enableBooking(secondTenant);
        jdbc.update("update establishment_settings set protected_booking_enabled=true,pending_minutes_per_professional_day=600,attempt_budget_enabled=true,session_limit=1,tenant_limit=5,budget_minutes=60,max_attempts_per_ip_hour=1 where establishment_id in (?,?)",
                firstTenant.establishmentId(), secondTenant.establishmentId());
        appointmentService.configureBookingIpMode("UNKNOWN");
        try {
            // MockMvc uses the same loopback address for both independent browser sessions.
            assertThat(confirm(firstTenant, "17987654321", "", 0, "198.51.100.9")).isEqualTo(302);
            assertThat(confirm(firstTenant, "17987654322", "", 1)).isEqualTo(302);
            MockHttpSession sharedSession = new MockHttpSession();
            assertThat(confirm(firstTenant, "17987654324", "", 4, null, sharedSession)).isEqualTo(302);
            assertThat(confirm(firstTenant, "17987654325", "", 5, null, sharedSession)).isEqualTo(400);
            assertThat(jdbc.queryForObject("select count(*) from booking_attempts where establishment_id=? and ip_address is not null",
                    Integer.class, firstTenant.establishmentId())).isZero();
            assertThat(jdbc.queryForList("select distinct status from appointments where establishment_id=?", String.class,
                    firstTenant.establishmentId())).containsOnly("PENDING_APPROVAL");
            assertThat(jdbc.queryForObject("select count(*) from appointments where establishment_id=? and client_ip is not null",
                    Integer.class, firstTenant.establishmentId())).isZero();

            // Phone quotas remain tenant-scoped and active in UNKNOWN mode.
            jdbc.update("update establishment_settings set max_attempts_per_phone_hour=1 where establishment_id=?", firstTenant.establishmentId());
            assertThat(confirm(firstTenant, "17987654323", "", 2)).isEqualTo(302);
            assertThat(confirm(firstTenant, "17987654323", "", 3)).isEqualTo(400);
            assertThat(confirm(firstTenant, "17987654326", "", 6)).isEqualTo(400);
            // Another tenant can use the same phone and loopback without inheriting this tenant's history.
            assertThat(confirm(secondTenant, "17987654323", "", 0)).isEqualTo(302);
        } finally {
            appointmentService.configureBookingIpMode("LEGACY_REMOTE_ADDR");
        }
    }

    @Test
    void unknownIpFailsClosedWhenCompensatingProtectionsAreNotEnabled() throws Exception {
        var data = bookingData();
        enableBooking(data);
        appointmentService.configureBookingIpMode("UNKNOWN");
        try {
            assertThat(confirm(data, "17987654321", "", 0)).isEqualTo(400);
            assertThat(attempts(data)).isZero();
            assertThat(jdbc.queryForObject("select count(*) from appointments where establishment_id=?", Integer.class,
                    data.establishmentId())).isZero();
        } finally {
            appointmentService.configureBookingIpMode("LEGACY_REMOTE_ADDR");
        }
    }

    @Test
    void concurrentAttemptsShareOnePhoneQuota() throws Exception {
        var data = bookingData();
        enableBooking(data);
        jdbc.update("update establishment_settings set max_attempts_per_phone_hour=1 where establishment_id=?",
                data.establishmentId());
        var barrier = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> first = pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return confirm(data, "17987654321", "", 0);
            });
            Future<Integer> second = pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return confirm(data, "17987654321", "", 1);
            });
            assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(302, 400);
            assertThat(attempts(data)).isEqualTo(2);
            assertThat(jdbc.queryForObject("select count(*) from appointments where establishment_id=?",
                    Integer.class, data.establishmentId())).isOne();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void expiredPendingReleasesFutureQuotaButRejectionStillCounts() throws Exception {
        var data = bookingData();
        enableBooking(data);
        jdbc.update("update establishment_settings set max_future_appointments_per_phone=1 where establishment_id=?",
                data.establishmentId());
        assertThat(confirm(data, "17987654321", "", 0)).isEqualTo(302);
        assertThat(confirm(data, "17987654321", "", 1)).isEqualTo(400);
        assertThat(attempts(data)).isEqualTo(2);
        jdbc.update("update appointments set created_at=? where establishment_id=?",
                LocalDateTime.now(clock).minusMinutes(6), data.establishmentId());
        assertThat(confirm(data, "17987654321", "", 1)).isEqualTo(302);
        assertThat(jdbc.queryForObject("select count(*) from appointments where establishment_id=? and status='EXPIRED'",
                Integer.class, data.establishmentId())).isOne();
        assertThat(attempts(data)).isEqualTo(3);
    }

    @Test
    void protectedModeCapsPendingMinutesButPreservesManualConfirmedBookings() throws Exception {
        var data = bookingData();
        enableBooking(data);
        jdbc.update("update establishment_settings set protected_booking_enabled=true,pending_minutes_per_professional_day=60,new_client_requires_approval=false where establishment_id=?", data.establishmentId());
        assertThat(confirm(data, "17987654321", "", 0)).isEqualTo(302);
        assertThat(jdbc.queryForObject("select status from appointments where establishment_id=?", String.class, data.establishmentId())).isEqualTo("PENDING_APPROVAL");
        assertThat(confirm(data, "17987654321", "", 1)).isEqualTo(400);
        assertThat(attempts(data)).isEqualTo(2);
        assertThat(appointmentService.createManual(establishment(data), null,
                new ManualAppointmentRequest("Manual", "17987654321", data.serviceId(), data.professionalId(), NINE.toLocalDate(), NINE.plusHours(2).toLocalTime(), null, false)).getStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
    }

    @Test
    void protectedCapacityAllowsExactCapAndDifferentProfessionalsAndTenants() throws Exception {
        var data = bookingData();
        enableBooking(data);
        jdbc.update("update establishment_settings set protected_booking_enabled=true,pending_minutes_per_professional_day=60 where establishment_id=?", data.establishmentId());
        jdbc.update("update service_items set duration_minutes=30 where id=?", data.serviceId());
        assertThat(confirm(data, "17987654321", "", 0)).isEqualTo(302);
        assertThat(confirm(data, "17987654322", "", 1)).isEqualTo(302);
        assertThat(confirm(data, "17987654321", "", 2)).isEqualTo(400);
        assertThat(attempts(data)).isEqualTo(3);
        var other = data.withProfessional(insertProfessional(data.establishmentId()));
        jdbc.update("insert into professional_services(professional_id,service_item_id) values (?,?)", other.professionalId(), data.serviceId());
        assertThat(confirm(other, "17987654323", "", 2)).isEqualTo(302);
        var secondTenant = bookingData();
        enableBooking(secondTenant);
        jdbc.update("update establishment_settings set protected_booking_enabled=true,pending_minutes_per_professional_day=60 where establishment_id=?", secondTenant.establishmentId());
        assertThat(secondTenant.establishmentId()).isNotEqualTo(data.establishmentId());
        assertThat(establishment(secondTenant).getSlug()).isNotEqualTo(establishment(data).getSlug());
        // Same phone as another tenant; only this tenant's own history counts.
        assertThat(jdbc.queryForObject("select count(*) from booking_attempts where establishment_id=? and phone_normalized=?", Integer.class, secondTenant.establishmentId(), "17987654321")).isZero();
        assertThat(confirm(secondTenant, "17987654321", "", 0)).isEqualTo(302);
    }

    @Test
    void concurrentRequestsCannotExceedPendingCapacity() throws Exception {
        var data = bookingData();
        enableBooking(data);
        jdbc.update("update establishment_settings set protected_booking_enabled=true, pending_minutes_per_professional_day=60 where establishment_id=?",
                data.establishmentId());
        var barrier = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> first = pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return confirm(data, "17987654321", "", 0);
            });
            Future<Integer> second = pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return confirm(data, "17987654322", "", 1);
            });
            assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(302, 400);
            assertThat(attempts(data)).isEqualTo(2);
            assertThat(jdbc.queryForObject("select count(*) from appointments where establishment_id=?",
                    Integer.class, data.establishmentId())).isOne();
        } finally {
            pool.shutdownNow();
        }
    }

    @Autowired
    private EstablishmentSettingsService settingsService;

    private void configure(BookingData data, boolean enabled, Integer minutes) {
        settingsService.update(establishment(data),
                new EstablishmentSettingsForm(false, 5, 3, 3, 10, 2, 3, 24, 120, true, enabled, minutes, false, null, null, null));
    }

    private long pendingId(BookingData data) {
        return jdbc.queryForObject("select id from appointments where establishment_id=? and status='PENDING_APPROVAL'",
                Long.class, data.establishmentId());
    }

    @Test
    void togglingPreservesBookingsAndKnownPhoneRequiresApprovalOnlyWhenProtected() throws Exception {
        var data = bookingData();
        enableBooking(data);
        assertThat(settingsService.forEstablishment(establishment(data)).isProtectedBookingEnabled()).isFalse();
        configure(data, false, null);
        assertThat(confirm(data, "17987654321", "", 0)).isEqualTo(302);
        configure(data, true, 60);
        assertThat(confirm(data, "17987654321", "", 1)).isEqualTo(302);
        long pending = pendingId(data);
        configure(data, false, 60);
        assertThat(confirm(data, "17987654321", "", 2)).isEqualTo(302);
        assertThat(status(pending)).isEqualTo("PENDING_APPROVAL");
        assertThat(jdbc.queryForObject("select count(*) from appointments where establishment_id=? and status='CONFIRMED'",
                Integer.class, data.establishmentId())).isEqualTo(2);
    }

    @Test
    void storedIntervalsSurviveCatalogChangesAndDuplicates() throws Exception {
        var data = bookingData();
        enableBooking(data);
        configure(data, true, 90);
        assertThat(confirm(data, "17987654321", "", 0)).isEqualTo(302);
        assertThat(confirm(data, "17987654321", "", 0)).isEqualTo(400);
        jdbc.update("update service_items set duration_minutes=30 where id=?", data.serviceId());
        assertThat(confirm(data, "17987654322", "", 1)).isEqualTo(302);
        assertThat(confirm(data, "17987654323", "", 2)).isEqualTo(400);
        assertThat(blockingCount(data, NINE, NINE.plusHours(4))).isEqualTo(2);
    }

    @Test
    void releaseOnApprovalRejectionAndExpiryAfterRollback() throws Exception {
        var data = bookingData();
        enableBooking(data);
        configure(data, true, 60);
        assertThat(confirm(data, "17987654321", "", 0)).isEqualTo(302);
        appointmentService.approve(pendingId(data), data.establishmentId());
        assertThat(confirm(data, "17987654322", "", 1)).isEqualTo(302);
        appointmentService.reject(pendingId(data), data.establishmentId());
        assertThat(confirm(data, "17987654323", "", 2)).isEqualTo(302);
        long old = pendingId(data);
        jdbc.update("update appointments set created_at=? where id=?", LocalDateTime.now(clock).minusMinutes(6), old);
        assertThat(confirm(data, "17987654324", "", 0)).isEqualTo(400);
        assertThat(status(old)).isEqualTo("PENDING_APPROVAL");
        assertThat(confirm(data, "17987654324", "", 3)).isEqualTo(302);
        assertThat(status(old)).isEqualTo("EXPIRED");
    }

    @Test
    void onlyIntersectionWithLocalDayCountsAtExactExpiryBoundary() throws Exception {
        var data = bookingData();
        enableBooking(data);
        configure(data, true, 90);
        var midnight = NINE.toLocalDate().atStartOfDay();
        insertAppointment(data, AppointmentStatus.PENDING_APPROVAL, midnight.minusMinutes(30),
                midnight.plusMinutes(30), LocalDateTime.now(clock).minusMinutes(5));
        assertThat(confirm(data, "17987654321", "", 0)).isEqualTo(302);
        jdbc.update("update service_items set duration_minutes=15 where id=?", data.serviceId());
        assertThat(confirm(data, "17987654322", "", 1)).isEqualTo(400);
    }

    private record Browser(MockHttpSession session, String csrf) {}

    private Browser browser() throws Exception {
        var result = securedMvc().perform(MockMvcRequestBuilders.get("/login")).andReturn();
        String token = ((CsrfToken) result.getRequest().getAttribute("_csrf")).getToken();
        return new Browser((MockHttpSession) result.getRequest().getSession(), token);
    }

    private org.springframework.test.web.servlet.MockMvc securedMvc() {
        return MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
    }

    private org.springframework.test.web.servlet.MvcResult submit(Browser browser, BookingData data,
            String action, String nonce, String name) throws Exception {
        var request = MockMvcRequestBuilders.post("/agenda/{slug}/" + action, establishment(data).getSlug())
                .session(browser.session()).param("_csrf", browser.csrf())
                .param("serviceId", "" + data.serviceId()).param("professionalId", "" + data.professionalId())
                .param("date", NINE.toLocalDate().toString()).param("time", "09:00")
                .param("customerName", name).param("customerPhone", "17987654321").param("website", "");
        if (nonce != null) request.param("reviewNonce", nonce);
        return securedMvc().perform(request).andReturn();
    }

    private String review(Browser browser, BookingData data) throws Exception {
        var result = submit(browser, data, "revisar", null, "Cliente Teste");
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        String nonce = (String) result.getModelAndView().getModel().get("reviewNonce");
        assertThat(result.getResponse().getContentAsString()).contains("name=\"reviewNonce\"", nonce);
        return nonce;
    }

    @Test
    void replayAfterLostResponseAndInvalidBindings() throws Exception {
        var data = bookingData();
        var other = bookingData();
        enableBooking(data);
        enableBooking(other);
        configure(data, true, 60);
        var client = browser();
        String nonce = review(client, data);
        String different = review(client, data);
        var first = submit(client, data, "confirmar", nonce, "Cliente Teste").getResponse();
        assertThat(first.getStatus()).isEqualTo(302);
        assertThat(first.getRedirectedUrl()).doesNotContain(nonce, "17987654321");
        assertThat(submit(client, data, "confirmar", nonce, "Cliente Teste").getResponse().getRedirectedUrl())
                .isEqualTo(first.getRedirectedUrl());
        assertThat(submit(client, data, "confirmar", nonce, "Outro").getResponse().getStatus()).isEqualTo(400);
        assertThat(submit(browser(), data, "confirmar", nonce, "Cliente Teste").getResponse().getStatus()).isEqualTo(400);
        assertThat(submit(client, other, "confirmar", nonce, "Cliente Teste").getResponse().getStatus()).isEqualTo(400);
        assertThat(submit(client, data, "confirmar", null, "Cliente Teste").getResponse().getStatus()).isEqualTo(400);
        assertThat(attempts(other)).isZero();
        assertThat(attempts(data)).isOne();
        assertThat(submit(client, data, "confirmar", different, "Cliente Teste").getResponse().getStatus()).isEqualTo(400);
        assertThat(attempts(data)).isEqualTo(2);
        assertThat(blockingCount(data, NINE, NINE.plusHours(1))).isOne();
    }

    @Test
    void secondPostFinishesCommittedAdmissionBeforeFirstResumes() throws Exception {
        raceSubmission(false);
    }

    @Test
    void unknownIpRechecksInterruptedAdmissionAndAllowsCompletedReceipt() throws Exception {
        assertThatThrownBy(() -> appointmentService.configureBookingIpMode("UNKNOWN "))
                .hasMessageContaining("APP_BOOKING_IP_MODE");
        appointmentService.configureBookingIpMode("UNKNOWN");
        try {
            raceSubmission(true);
        } finally {
            appointmentService.configureBookingIpMode("LEGACY_REMOTE_ADDR");
        }
    }

    private void raceSubmission(boolean changePolicy) throws Exception {
        var data = bookingData();
        enableBooking(data);
        budget(data, 1, 1);
        var client = browser();
        String nonce = review(client, data);
        var paused = new java.util.concurrent.CountDownLatch(1);
        var resume = new java.util.concurrent.CountDownLatch(1);
        var original = new ThreadLocal<Boolean>();
        var manager = (org.springframework.transaction.ConfigurableTransactionManager) transactionManager;
        var listener = new org.springframework.transaction.TransactionExecutionListener() {
            @Override
            public void afterCommit(org.springframework.transaction.TransactionExecution tx, Throwable failure) {
                if (original.get() == null || attempts(data) == 0) return;
                original.remove();
                paused.countDown();
                try {
                    assertThat(resume.await(15, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    throw new AssertionError(ex);
                }
            }
        };
        var pool = Executors.newSingleThreadExecutor();
        manager.addListener(listener);
        try {
            var first = pool.submit(() -> {
                original.set(true);
                return submit(client, data, "confirmar", nonce, "Cliente Teste").getResponse();
            });
            assertThat(paused.await(15, TimeUnit.SECONDS)).isTrue();
            assertThat(blockingCount(data, NINE, NINE.plusHours(1))).isZero();
            if (changePolicy) {
                jdbc.update("update establishment_settings set attempt_budget_enabled=false where establishment_id=?", data.establishmentId());
                resume.countDown();
                assertThat(first.get(15, TimeUnit.SECONDS).getStatus()).isEqualTo(400);
                assertThat(submit(client, data, "confirmar", nonce, "Cliente Teste").getResponse().getStatus()).isEqualTo(400);
                jdbc.update("update establishment_settings set attempt_budget_enabled=true, protected_booking_enabled=false where establishment_id=?", data.establishmentId());
                assertThat(submit(client, data, "confirmar", nonce, "Cliente Teste").getResponse().getStatus()).isEqualTo(400);
                assertThat(blockingCount(data, NINE, NINE.plusHours(1))).isZero();
                budget(data, 1, 1);
            }
            var second = submit(client, data, "confirmar", nonce, "Cliente Teste").getResponse();
            resume.countDown();
            assertThat(second.getStatus()).isEqualTo(302);
            if (changePolicy) {
                jdbc.update("update establishment_settings set attempt_budget_enabled=false, protected_booking_enabled=false where establishment_id=?", data.establishmentId());
                assertThat(submit(client, data, "confirmar", nonce, "Cliente Teste").getResponse().getRedirectedUrl())
                        .isEqualTo(second.getRedirectedUrl());
            } else {
                assertThat(first.get(15, TimeUnit.SECONDS).getRedirectedUrl()).isEqualTo(second.getRedirectedUrl());
            }
            assertThat(spent(data)).isOne();
            assertThat(attempts(data)).isOne();
            assertThat(blockingCount(data, NINE, NINE.plusHours(1))).isOne();
        } finally {
            resume.countDown();
            pool.shutdownNow();
            manager.getTransactionExecutionListeners().remove(listener);
        }
    }

    @Test
    void expiredOrMissingNonceCannotRecreateAfterCleanup() throws Exception {
        var data = bookingData();
        enableBooking(data);
        var client = browser();
        var form = new PublicBookingForm(data.serviceId(), data.professionalId(), NINE.toLocalDate(),
                NINE.toLocalTime(), "Cliente Teste", "17987654321", "");
        String expired = BookingReviews.issue(client.session(), data.establishmentId(), form, clock.instant().minusSeconds(1800));
        jdbc.update("""
                insert into booking_submissions(establishment_id, digest, admitted, created_at)
                select ?, cast(n as text), true, current_timestamp - interval '25 hours' from generate_series(1,101) n
                """, data.establishmentId());
        assertThat(confirm(data, "17987654322", "", 1)).isEqualTo(302);
        assertThat(jdbc.queryForObject("select count(*) from booking_submissions where establishment_id=?",
                Integer.class, data.establishmentId())).isEqualTo(2);
        assertThat(submit(client, data, "confirmar", expired, "Cliente Teste").getResponse().getStatus()).isEqualTo(400);
        assertThat(submit(client, data, "confirmar", null, "Cliente Teste").getResponse().getStatus()).isEqualTo(400);
        assertThat(attempts(data)).isOne();
        assertThat(blockingCount(data, NINE, NINE.plusHours(1))).isZero();
    }

    @Test
    void deniedSubmissionStaysDeniedAfterQuotaResets() throws Exception {
        var data = bookingData();
        enableBooking(data);
        budget(data, 3, 3);
        var client = browser();
        String nonce = review(client, data);
        jdbc.update("update establishment_settings set max_attempts_per_phone_hour=1 where establishment_id=?",
                data.establishmentId());
        assertThat(confirm(data, "17987654321", "honeypot", 1)).isEqualTo(400);
        assertThat(submit(client, data, "confirmar", nonce, "Cliente Teste").getResponse().getStatus()).isEqualTo(400);
        jdbc.update("update booking_attempts set created_at=current_timestamp - interval '2 hours' where establishment_id=?",
                data.establishmentId());
        assertThat(submit(client, data, "confirmar", nonce, "Cliente Teste").getResponse().getStatus()).isEqualTo(400);
        assertThat(spent(data)).isEqualTo(2);
        assertThat(attempts(data)).isEqualTo(2);
        assertThat(blockingCount(data, NINE, NINE.plusHours(1))).isZero();
    }

    private void budget(BookingData data, Integer session, Integer shop) {
        settingsService.update(establishment(data), new EstablishmentSettingsForm(false, 5, 3, 3, 10,
                2, 3, 24, 120, true, true, 120, true, session, shop, 5));
    }

    private int spent(BookingData data) {
        return jdbc.queryForObject("select used from booking_budgets where establishment_id=? and scope_key='tenant'",
                Integer.class, data.establishmentId());
    }

    @Test
    void sameNetworkSessionsAndShopsHaveIndependentBudgets() throws Exception {
        var a = bookingData();
        var b = bookingData();
        enableBooking(a);
        enableBooking(b);
        budget(a, 1, 2);
        budget(b, 1, 2);
        var family = browser();
        var neighbor = browser();
        String first = review(family, a);
        String retry = review(family, a);
        String another = review(neighbor, a);
        String elsewhere = review(family, b);
        var receipt = submit(family, a, "confirmar", first, "Cliente Teste").getResponse();
        assertThat(receipt.getStatus()).isEqualTo(302);
        configure(a, false, null);
        assertThat(submit(family, a, "confirmar", first, "Cliente Teste").getResponse().getRedirectedUrl())
                .isEqualTo(receipt.getRedirectedUrl());
        budget(a, 1, 2);
        assertThat(submit(family, a, "confirmar", retry, "Cliente Teste").getResponse().getContentAsString())
                .contains("WhatsApp");
        assertThat(spent(a)).isOne();
        assertThat(attempts(a)).isOne();
        appointmentService.reject(pendingId(a), a.establishmentId());
        assertThat(submit(neighbor, a, "confirmar", another, "Cliente Teste").getResponse().getStatus()).isEqualTo(302);
        assertThat(submit(family, b, "confirmar", elsewhere, "Cliente Teste").getResponse().getStatus()).isEqualTo(302);
        assertThat(spent(a)).isEqualTo(2);
        assertThat(spent(b)).isOne();
        var manual = new ManualAppointmentRequest("Manual", "17987654321", a.serviceId(), a.professionalId(),
                NINE.toLocalDate(), NINE.plusHours(2).toLocalTime(), null, false);
        assertThat(appointmentService.createManual(establishment(a), null, manual).getStatus())
                .isEqualTo(AppointmentStatus.CONFIRMED);
        assertThat(spent(a)).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                select count(distinct scope_key) from booking_budgets where establishment_id in (?,?)
                and scope_key ~ '^[0-9a-f]{64}$'
                """, Integer.class, a.establishmentId(), b.establishmentId())).isEqualTo(3);
    }

    @Test
    void concurrentLastAdmissionAndTemporaryDenialDoNotExtendWindow() throws Exception {
        var data = bookingData();
        enableBooking(data);
        budget(data, 1, 1);
        var a = browser();
        var b = browser();
        String one = review(a, data);
        String two = review(b, data);
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var left = pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return submit(a, data, "confirmar", one, "Cliente Teste").getResponse().getStatus();
            });
            var right = pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return submit(b, data, "confirmar", two, "Cliente Teste").getResponse().getStatus();
            });
            assertThat(List.of(left.get(15, TimeUnit.SECONDS), right.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(302, 400);
            Browser loser = left.get() == 400 ? a : b;
            String nonce = loser == a ? one : two;
            var query = "select max(expires_at) from booking_budgets where establishment_id=?";
            var deadline = jdbc.queryForObject(query, java.sql.Timestamp.class, data.establishmentId());
            for (int i = 0; i < 2; i++) {
                var response = submit(loser, data, "confirmar", nonce, "Cliente Teste").getResponse();
                assertThat(response.getStatus()).isEqualTo(400);
                assertThat(response.getContentAsString()).contains("Tente mais tarde");
            }
            assertThat(jdbc.queryForObject(query, java.sql.Timestamp.class, data.establishmentId())).isEqualTo(deadline);
            assertThat(jdbc.queryForObject("select count(*) from booking_budgets where establishment_id=?",
                    Integer.class, data.establishmentId())).isEqualTo(2);
            assertThat(jdbc.queryForObject("select count(*) from booking_submissions where establishment_id=?",
                    Integer.class, data.establishmentId())).isOne();
            assertThat(spent(data)).isOne();
            assertThat(attempts(data)).isOne();
            appointmentService.reject(pendingId(data), data.establishmentId());
            jdbc.update("update booking_budgets set expires_at=current_timestamp where establishment_id=?", data.establishmentId());
            assertThat(submit(loser, data, "confirmar", nonce, "Cliente Teste").getResponse().getStatus()).isEqualTo(302);
            assertThat(spent(data)).isOne();
            assertThat(attempts(data)).isEqualTo(2);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void budgetValidationAndBoundedCleanup() throws Exception {
        var data = bookingData();
        enableBooking(data);
        assertThatThrownBy(() -> budget(data, null, 2)).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> budget(data, 3, 2)).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> jdbc.update("update establishment_settings set attempt_budget_enabled=true where establishment_id=?",
                data.establishmentId())).isInstanceOf(DataAccessException.class);
        jdbc.update("""
                insert into booking_budgets(establishment_id,scope_key,expires_at,used)
                select ?, lpad(n::text,64,'0'), current_timestamp - interval '1 minute', 1 from generate_series(1,101) n
                """, data.establishmentId());
        assertThat(confirm(data, "17987654321", "", 0)).isEqualTo(302);
        assertThat(jdbc.queryForObject("select count(*) from booking_budgets where establishment_id=?",
                Integer.class, data.establishmentId())).isOne();
    }

    private BookingData bookingData() {
        int suffix = SEQUENCE.incrementAndGet();
        long requestedEstablishmentId = 10_000L + suffix;
        long establishmentId = jdbc.queryForObject("""
                INSERT INTO establishments(id, name, slug, whatsapp, active)
                VALUES (?, ?, ?, '5517999999999', true)
                RETURNING id
                """, Long.class, requestedEstablishmentId, "Tenant " + suffix, "tenant-" + suffix);
        jdbc.update("""
                INSERT INTO establishment_settings(establishment_id, pending_expiration_minutes)
                VALUES (?, 5)
                """, establishmentId);
        long customerId = jdbc.queryForObject("""
                INSERT INTO customers(establishment_id, name, phone_normalized)
                VALUES (?, 'Cliente Teste', ?)
                RETURNING id
                """, Long.class, establishmentId, "17" + String.format("%09d", suffix));
        long serviceId = jdbc.queryForObject("""
                INSERT INTO service_items(establishment_id, name, duration_minutes, active)
                VALUES (?, 'Servico Teste', 60, true)
                RETURNING id
                """, Long.class, establishmentId);
        long professionalId = insertProfessional(establishmentId);
        return new BookingData(establishmentId, customerId, serviceId, professionalId);
    }

    private long insertProfessional(long establishmentId) {
        return jdbc.queryForObject("""
                INSERT INTO professionals(establishment_id, name, active)
                VALUES (?, 'Profissional Teste', true)
                RETURNING id
                """, Long.class, establishmentId);
    }

    private long insertAppointment(
            BookingData data,
            AppointmentStatus status,
            LocalDateTime start,
            LocalDateTime end,
            LocalDateTime createdAt
    ) {
        return jdbc.queryForObject("""
                INSERT INTO appointments(
                    establishment_id, customer_id, service_item_id, professional_id,
                    start_at, end_at, status, public_token, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING id
                """, Long.class,
                data.establishmentId(), data.customerId(), data.serviceId(), data.professionalId(),
                start, end, status.name(), token(), createdAt, createdAt);
    }

    private int blockingCount(BookingData data, LocalDateTime start, LocalDateTime end) {
        return jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM appointments
                WHERE establishment_id = ?
                  AND professional_id = ?
                  AND status IN ('CONFIRMED', 'PENDING_APPROVAL')
                  AND start_at < ?
                  AND end_at > ?
                """, Integer.class, data.establishmentId(), data.professionalId(), end, start);
    }

    private int blockingCount(long establishmentId, LocalDateTime start, LocalDateTime end) {
        return jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM appointments
                WHERE establishment_id = ?
                  AND status IN ('CONFIRMED', 'PENDING_APPROVAL')
                  AND start_at < ?
                  AND end_at > ?
                """, Integer.class, establishmentId, end, start);
    }

    private String status(long appointmentId) {
        return jdbc.queryForObject("SELECT status FROM appointments WHERE id = ?", String.class, appointmentId);
    }

    private void assertOverlapViolation(Runnable insert) {
        assertThatThrownBy(insert::run)
                .isInstanceOf(DataAccessException.class)
                .satisfies(error -> assertSqlState(error, "23P01"));
    }

    private void assertSqlState(Throwable error, String expected) {
        Throwable current = error;
        while (current != null && !(current instanceof SQLException)) {
            current = current.getCause();
        }
        assertThat(current).isInstanceOf(SQLException.class);
        assertThat(((SQLException) current).getSQLState()).isEqualTo(expected);
    }

    private void await(CyclicBarrier barrier) {
        try {
            barrier.await(10, TimeUnit.SECONDS);
        } catch (Exception ex) {
            throw new IllegalStateException("Concurrency test barrier failed", ex);
        }
    }

    private String token() {
        return UUID.randomUUID().toString();
    }

    private record BookingData(long establishmentId, long customerId, long serviceId, long professionalId) {

        BookingData withProfessional(long newProfessionalId) {
            return new BookingData(establishmentId, customerId, serviceId, newProfessionalId);
        }
    }
}
