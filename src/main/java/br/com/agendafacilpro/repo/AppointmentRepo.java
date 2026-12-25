package br.com.agendafacilpro.repo;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.repository.query.Param;

import br.com.agendafacilpro.domain.Appointment;
import br.com.agendafacilpro.domain.AppointmentStatus;

public interface AppointmentRepo extends JpaRepository<Appointment, Long> {

    interface Submission {
        boolean getAdmitted();
        Long getResult();
    }

    @Query(value = """
            select admitted, appointment_id as result from booking_submissions
            where establishment_id=:tenant and digest=:digest
            """, nativeQuery = true)
    Optional<Submission> submission(long tenant, String digest);

    @Modifying
    @Query(value = """
            insert into booking_submissions(establishment_id, digest, admitted)
            values (:tenant, :digest, :admitted)
            """, nativeQuery = true)
    void claim(long tenant, String digest, boolean admitted);

    @Modifying
    @Query(value = """
            update booking_submissions set appointment_id=:result
            where establishment_id=:tenant and digest=:digest and admitted and appointment_id is null
            """, nativeQuery = true)
    int completeSubmission(long tenant, String digest, long result);

    @Modifying
    @Query(value = """
            delete from booking_submissions where (establishment_id, digest) in
              (select establishment_id, digest from booking_submissions
               where created_at < current_timestamp - interval '24 hours'
               order by created_at limit 100 for update skip locked)
            """, nativeQuery = true)
    int pruneSubmissions();

    @Query(value = "select reserve_booking_budget(:shop, :browser, :shopCap, :browserCap, :minutes)", nativeQuery = true)
    boolean reserveBudget(long shop, String browser, int shopCap, int browserCap, int minutes);

    @Modifying
    @Query(value = """
            delete from booking_budgets where (establishment_id, scope_key) in
                (select establishment_id, scope_key from booking_budgets where expires_at <= current_timestamp
                 order by expires_at limit 100 for update skip locked)
            """, nativeQuery = true)
    int pruneBudgets();

    // The PostgreSQL row is also used by provisioning; take this lock before altering the tenant's schedule.
    @Query(value = "select id from establishments where id = :establishmentId for update", nativeQuery = true)
    Optional<Long> lockEstablishmentSchedule(@Param("establishmentId") Long establishmentId);

    @Query("""
    select count(a)>0 from Appointment a
    where a.establishment.id=:establishmentId
      and (:professionalId is null or a.professional.id=:professionalId)
      and a.startAt<:endAt and a.endAt>:startAt
      and a.status in :statuses
  """)
    boolean existsBlockingOverlapForBlock(@Param("establishmentId") Long establishmentId,
            @Param("professionalId") Long professionalId, @Param("startAt") LocalDateTime startAt,
            @Param("endAt") LocalDateTime endAt, @Param("statuses") Collection<AppointmentStatus> statuses);

    Optional<Appointment> findByIdAndEstablishmentId(Long id, Long establishmentId);

    Optional<Appointment> findByEstablishmentIdAndPublicToken(Long establishmentId, String publicToken);

    boolean existsByPublicToken(String publicToken);

    long countByEstablishmentIdAndStartAtBetween(Long id, LocalDateTime start, LocalDateTime end);

    long countByEstablishmentIdAndStatusAndStartAtBetween(Long id, AppointmentStatus status, LocalDateTime start, LocalDateTime end);

    long countByEstablishmentIdAndStatusInAndStartAtBetween(Long id, Collection<AppointmentStatus> statuses, LocalDateTime start, LocalDateTime end);

    List<Appointment> findByEstablishmentIdAndStatusOrderByStartAtAsc(Long id, AppointmentStatus status);

    List<Appointment> findByEstablishmentIdAndStartAtBetweenOrderByStartAtAsc(Long id, LocalDateTime start, LocalDateTime end);

    List<Appointment> findByEstablishmentIdAndStatusInAndStartAtBetweenOrderByStartAtAsc(Long id, Collection<AppointmentStatus> statuses, LocalDateTime start, LocalDateTime end);

    List<Appointment> findTop20ByEstablishmentIdAndStatusInOrderByStartAtDesc(Long id, Collection<AppointmentStatus> statuses);

    List<Appointment> findByEstablishmentIdAndStatusAndStartAtLessThanEqual(Long id, AppointmentStatus status, LocalDateTime now);

    List<Appointment> findByEstablishmentIdAndStatusAndCreatedAtBefore(Long id, AppointmentStatus status, LocalDateTime createdBefore);

    long countByEstablishmentIdAndServiceItemId(Long establishmentId, Long serviceItemId);

    long countByEstablishmentIdAndProfessionalId(Long establishmentId, Long professionalId);

    @Query("""
    select sum(a.serviceItem.price)
    from Appointment a
    where a.establishment.id=:establishmentId
      and a.status in :statuses
      and a.startAt>=:startAt and a.startAt<:endAt
  """)
    BigDecimal sumServicePricesByStatusInAndStartAtBetween(@Param("establishmentId") Long establishmentId, @Param("statuses") Collection<AppointmentStatus> statuses, @Param("startAt") LocalDateTime startAt, @Param("endAt") LocalDateTime endAt);

    @Query("""
    select count(a)>0 from Appointment a
    where a.establishment.id=:establishmentId and a.professional.id=:professionalId
      and a.status in :statuses and a.startAt<:endAt and a.endAt>:startAt
      and (:ignoreId is null or a.id<>:ignoreId)
  """)
    boolean existsBlockingOverlap(@Param("establishmentId") Long establishmentId, @Param("professionalId") Long professionalId, @Param("startAt") LocalDateTime startAt, @Param("endAt") LocalDateTime endAt, @Param("statuses") Collection<AppointmentStatus> statuses, @Param("ignoreId") Long ignoreId);

    @Query("""
    select count(a) from Appointment a
    where a.establishment.id=:establishmentId
      and a.customer.phoneNormalized=:phoneNormalized
      and a.status in :statuses
      and a.startAt>:now
  """)
    long countFutureByPhone(@Param("establishmentId") Long establishmentId, @Param("phoneNormalized") String phoneNormalized, @Param("statuses") Collection<AppointmentStatus> statuses, @Param("now") LocalDateTime now);

    // Only public bookings enter PENDING_APPROVAL. Manual bookings are always confirmed.
    @Query(value = """
            select coalesce(sum(extract(epoch from
                (least(end_at, :dayEnd) - greatest(start_at, :dayStart)))), 0)
            from appointments
            where establishment_id = :establishmentId and professional_id = :professionalId
              and status = 'PENDING_APPROVAL' and start_at < :dayEnd and end_at > :dayStart
            """, nativeQuery = true)
    BigDecimal pendingSeconds(@Param("establishmentId") Long establishmentId,
            @Param("professionalId") Long professionalId, @Param("dayStart") LocalDateTime dayStart,
            @Param("dayEnd") LocalDateTime dayEnd);

    @Query("""
    select a from Appointment a
    where a.establishment.id=:establishmentId
      and a.startAt>=:startAt and a.startAt<:endAt
      and (:professionalId is null or a.professional.id=:professionalId)
      and (:status is null or a.status=:status)
    order by a.startAt asc
  """)
    List<Appointment> findAgenda(@Param("establishmentId") Long establishmentId, @Param("startAt") LocalDateTime startAt, @Param("endAt") LocalDateTime endAt, @Param("professionalId") Long professionalId, @Param("status") AppointmentStatus status);
}
