package vn.moc.delivery;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import vn.moc.auth.CurrentUser;
import vn.moc.common.ApiException;
import vn.moc.order.OrderRepository;

@RestController
public class ParcelController {
  private final JdbcTemplate db;
  private final DeliveryService deliveries;
  private final DeliveryPhoto photos;
  private final OrderRepository orders;
  private final ShipperAvailability availability;
  private final CodLimits cod;

  public ParcelController(JdbcTemplate db, DeliveryService deliveries, DeliveryPhoto photos,
      OrderRepository orders, ShipperAvailability availability, CodLimits cod) {
    this.db=db;
    this.deliveries=deliveries;
    this.photos=photos;
    this.orders=orders;
    this.availability=availability;
    this.cod=cod;
  }

  public record Meeting(String location,OffsetDateTime at,boolean confirmed,String changeNote) {}
  public record Incoming(long orderId,long revision,String from,String note,boolean released,boolean accepted,
                         Meeting meeting) {}
  public record History(long id,String action,String actor,String holder,String target,String note,
                        boolean photo,OffsetDateTime at) {}

  @GetMapping("/api/shipper/parcels")
  public List<Incoming> incoming(@AuthenticationPrincipal CurrentUser user) {
    deliveries.role(user,"SHIPPER");
    return db.query("""
        SELECT d.order_id,d.parcel_revision,u.name,e.note,d.released,d.accepted,
          d.meeting_location,d.meeting_at,d.meeting_confirmed,d.meeting_change_note
        FROM order_delivery d JOIN app_user u ON u.id=d.shipper_id
        JOIN LATERAL (SELECT note FROM parcel_event WHERE order_id=d.order_id
          AND action='TRANSFER' ORDER BY id DESC LIMIT 1) e ON true
        WHERE d.successor=? ORDER BY d.order_id
        """,(r,n)->new Incoming(r.getLong(1),r.getLong(2),r.getString(3),r.getString(4),
            r.getBoolean(5),r.getBoolean(6),new Meeting(r.getString(7),r.getObject(8,OffsetDateTime.class),
                r.getBoolean(9),r.getString(10))),user.id());
  }

  @GetMapping({"/api/admin/parcels/{id}/meeting","/api/shipper/parcels/{id}/meeting"})
  public Meeting meeting(@PathVariable long id,@AuthenticationPrincipal CurrentUser user) {
    boolean admin=user!=null && "ADMIN".equals(user.role());
    deliveries.role(user,admin?"ADMIN":"SHIPPER");
    return db.query("""
        SELECT meeting_location,meeting_at,meeting_confirmed,meeting_change_note FROM order_delivery
        WHERE order_id=? AND (? OR shipper_id=? OR successor=?)
        """,(r,n)->new Meeting(r.getString(1),r.getObject(2,OffsetDateTime.class),r.getBoolean(3),r.getString(4)),
        id,admin,user.id(),user.id()).stream().findFirst().orElseThrow(ApiException::missing);
  }

  @GetMapping("/api/shipper/parcels/{id}")
  public java.util.Map<String,String> instruction(@PathVariable long id,@AuthenticationPrincipal CurrentUser user) {
    deliveries.role(user,"SHIPPER");
    return db.query("""
        SELECT concat_ws(' · ',u.name,e.note) FROM parcel_event e
        JOIN order_delivery d ON d.order_id=e.order_id LEFT JOIN app_user u ON u.id=d.successor
        WHERE d.order_id=? AND d.shipper_id=? AND d.custody IN ('RETURN_REQUESTED','TRANSFER_PENDING')
          AND e.action IN ('TRANSFER','RETURN') ORDER BY e.id DESC LIMIT 1
        """,(r,n)->java.util.Map.of("instruction",r.getString(1)),id,user.id()).stream()
        .findFirst().orElseThrow(ApiException::missing);
  }

  @GetMapping("/api/admin/parcels/{id}")
  public List<History> history(@PathVariable long id,@AuthenticationPrincipal CurrentUser user) {
    deliveries.role(user,"ADMIN");
    return db.query("""
        SELECT e.id,e.action,a.name,h.name,t.name,e.note,e.photo IS NOT NULL,e.created_at
        FROM parcel_event e JOIN app_user a ON a.id=e.actor JOIN app_user h ON h.id=e.holder
        LEFT JOIN app_user t ON t.id=e.target WHERE e.order_id=? ORDER BY e.id DESC
        """,(r,n)->new History(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),
            r.getString(5),r.getString(6),r.getBoolean(7),r.getObject(8,OffsetDateTime.class)),id);
  }

  @GetMapping(value="/api/admin/parcels/{id}/photo/{event}",produces="image/jpeg")
  public ResponseEntity<byte[]> photo(@PathVariable long id,@PathVariable long event,
      @AuthenticationPrincipal CurrentUser user) {
    deliveries.role(user,"ADMIN");
    byte[] data=db.query("SELECT photo FROM parcel_event WHERE order_id=? AND id=? AND photo IS NOT NULL",
        (r,n)->r.getBytes(1),id,event).stream().findFirst().orElseThrow(ApiException::missing);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(data);
  }

  enum Action { RETURN, RETURNED, RECEIVE, TRANSFER, RELEASE, ACCEPT, APPROVE, REVOKE,
                EXTEND, EXPLAIN, LOST, DAMAGED, RECOVER, PROPOSE_MEETING, CONFIRM_MEETING, CHANGE_MEETING }
  private static void check(boolean valid) {
    if (!valid) throw ApiException.bad("Không thể thực hiện ở bước này. Hãy tải lại thông tin kiện hàng.");
  }

  @PostMapping({"/api/admin/parcels/{id}","/api/shipper/parcels/{id}"})
  @Transactional
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void update(@PathVariable long id,@AuthenticationPrincipal CurrentUser user,
      @RequestParam Action action,@RequestParam long revision,@RequestParam(defaultValue="") String note,
      @RequestParam(required=false) Long target,@RequestParam(defaultValue="0") int minutes,
      @RequestParam(required=false) MultipartFile photo,
      @RequestParam(required=false) String location,
      @RequestParam(required=false)
      @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME)
      OffsetDateTime meetingAt) {
    boolean staff=switch(action) {
      case RELEASE,ACCEPT,RETURNED,EXPLAIN,PROPOSE_MEETING,CONFIRM_MEETING,CHANGE_MEETING -> false;
      default -> true;
    };
    deliveries.role(user,staff?"ADMIN":"SHIPPER");
    orders.lockOrder(id);
    var d=deliveries.view(id);
    check(("SHIPPING".equals(d.orderStatus()) || "CONFIRMED".equals(d.orderStatus())
        || (action==Action.RETURNED && "CANCELLED".equals(d.orderStatus()))) && d.shipperId()!=null);
    Long next=db.queryForObject("SELECT successor FROM order_delivery WHERE order_id=?",Long.class,id);
    boolean recipient=action==Action.ACCEPT || action==Action.CONFIRM_MEETING || action==Action.CHANGE_MEETING;
    if (!staff && !Objects.equals(user.id(),recipient ? next : d.shipperId()))
      throw ApiException.missing();
    if (revision<d.parcelRevision() && Boolean.TRUE.equals(db.queryForObject("""
        SELECT EXISTS(SELECT 1 FROM parcel_event WHERE order_id=? AND revision=? AND actor=? AND action=?)
        """,Boolean.class,id,revision,user.id(),action.name()))) return;
    check(revision==d.parcelRevision());
    note=note.strip();
    if (note.length()>500 || ((staff || action==Action.EXPLAIN || action==Action.CHANGE_MEETING) && note.isEmpty()))
      throw ApiException.bad("Nhập nội dung từ 1 đến 500 ký tự");
    String state=d.custody();
    boolean held="WITH_SHIPPER".equals(state);
    boolean transfer="TRANSFER_PENDING".equals(state);
    byte[] image=null;
    switch(action) {
      case EXTEND -> {
        check(held && d.dueAt()!=null && minutes>=15 && minutes<=1440);
        db.update("""
            UPDATE order_delivery SET extended_until=greatest(?,statement_timestamp())+make_interval(mins=>?)
            WHERE order_id=?
            """,d.dueAt(),minutes,id);
        note=minutes+" phút · "+note.substring(0,Math.min(475,note.length()));
      }
      case EXPLAIN -> {
        check(held && d.dueAt()!=null && d.alertStage()>0 && !d.explained());
        db.update("UPDATE order_delivery SET explained=true WHERE order_id=?",id);
      }
      case RETURN -> {
        check(held);
        state(id,"RETURN_REQUESTED");
      }
      case RETURNED -> {
        check("RETURN_REQUESTED".equals(state));
        state(id,"RETURN_PENDING");
      }
      case RECEIVE,RECOVER -> {
        check(action==Action.RECEIVE ? "RETURN_PENDING".equals(state)
            : "LOST".equals(state) || "DAMAGED".equals(state));
        db.update("""
            UPDATE order_delivery SET custody='AT_WAREHOUSE',status='FAILED',started_at=NULL,
              failed_at=statement_timestamp(),failure_reason='Kho đã nhận lại kiện hàng'
            WHERE order_id=?
            """,id);
      }
      case TRANSFER -> {
        check(held && target!=null && !target.equals(d.shipperId()));
        eligible(id,target,d);
        next=target;
        db.update("UPDATE order_delivery SET custody='TRANSFER_PENDING',successor=? WHERE order_id=?",next,id);
      }
      case PROPOSE_MEETING -> {
        check(transfer && !d.released());
        location=location==null?"":location.strip();
        if (location.isEmpty() || location.length()>300 || meetingAt==null || !meetingAt.isAfter(OffsetDateTime.now()))
          throw ApiException.bad("Nhập điểm hẹn từ 1 đến 300 ký tự và thời gian hẹn trong tương lai");
        db.update("""
            UPDATE order_delivery SET meeting_location=?,meeting_at=?,meeting_confirmed=false,meeting_change_note=NULL
            WHERE order_id=?
            """,location,meetingAt,id);
        note=location+" · "+meetingAt.atZoneSameInstant(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
            .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))+" (giờ Việt Nam)";
      }
      case CONFIRM_MEETING -> {
        check(transfer && !d.released());
        var meeting=meeting(id,user);
        check(meeting.location()!=null && meeting.at()!=null && meeting.changeNote()==null && !meeting.confirmed());
        if (!meeting.at().isAfter(OffsetDateTime.now()))
          throw ApiException.bad("Điểm hẹn đã quá giờ. Hãy đề nghị shipper cập nhật thời gian mới");
        db.update("UPDATE order_delivery SET meeting_confirmed=true WHERE order_id=?",id);
      }
      case CHANGE_MEETING -> {
        check(transfer && !d.released());
        check(meeting(id,user).location()!=null);
        db.update("UPDATE order_delivery SET meeting_confirmed=false,meeting_change_note=? WHERE order_id=?",note,id);
      }
      case RELEASE -> {
        check(transfer && !d.released());
        if (!meeting(id,user).confirmed())
          throw ApiException.bad("Shipper nhận hàng phải xác nhận điểm hẹn trước khi bàn giao");
        if (photo==null || photo.isEmpty()) throw ApiException.bad("Cần ảnh bàn giao kiện hàng");
        image=photos.normalize(photo);
        db.update("UPDATE order_delivery SET released=true WHERE order_id=?",id);
      }
      case ACCEPT -> {
        check(transfer && d.released() && !d.accepted());
        db.update("UPDATE order_delivery SET accepted=true WHERE order_id=?",id);
      }
      case REVOKE -> {
        check(transfer);
        db.update("""
            UPDATE order_delivery SET custody='WITH_SHIPPER',successor=NULL,released=false,accepted=false
            WHERE order_id=?
            """,id);
      }
      case APPROVE -> {
        check(transfer && d.released() && d.accepted());
        eligible(id,next,d);
        db.update("UPDATE shop_order SET status='SHIPPING' WHERE id=? AND status='CONFIRMED'",id);
        db.update("""
            UPDATE order_delivery SET custody='WITH_SHIPPER',shipper_id=successor,successor=NULL,
              released=false,accepted=false,assigned_by=?,assigned_at=statement_timestamp(),
              status='OUT_FOR_DELIVERY',started_at=statement_timestamp(),failed_at=NULL,
              failure_kind=NULL,failure_reason=NULL WHERE order_id=?
            """,user.id(),id);
        db.update("""
            INSERT INTO order_delivery_event(order_id,actor_id,action,note)
            VALUES (?,?,'SHIPPER_REASSIGNED','Đã bàn giao cho shipper tiếp tục giao hàng')
            """,id,user.id());
      }
      case LOST,DAMAGED -> {
        check(held || "RETURN_PENDING".equals(state) || "RETURN_REQUESTED".equals(state));
        state(id,action.name());
        incident(id,d.shipperId(),action==Action.LOST?"Thất lạc kiện hàng":"Kiện hàng hư hỏng",revision);
      }
    }
    db.update("""
        INSERT INTO parcel_event(order_id,revision,actor,holder,target,action,note,photo)
        VALUES (?,?,?,?,?,?,?,?)
        """,id,revision,user.id(),d.shipperId(),next,action.name(),note,image);
    notify(id,action==Action.APPROVE?next:d.shipperId(),"PARCEL_"+action,true);
    if (action==Action.TRANSFER || action==Action.RELEASE || action==Action.PROPOSE_MEETING)
      notify(id,next,"PARCEL_INCOMING",false);
  }

  private void eligible(long id,long target,DeliveryView d) {
    deliveries.payable(id);
    check(!Boolean.TRUE.equals(db.queryForObject("""
        SELECT EXISTS(SELECT 1 FROM order_dispute WHERE order_id=? AND kind='DELIVERY_FAULT'
          AND fault_role='CUSTOMER' AND state='OPEN')
        """,Boolean.class,id)));
    var today=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
    check(d.redeliveryDate()==null || !d.redeliveryDate().isAfter(today));
    availability.require(target,availability.orderWindow(id));
    if ("COD".equals(d.paymentMethod()) && !"PAID".equals(d.paymentStatus())) cod.requireAvailable(target);
  }

  private void state(long id,String value) {
    db.update("UPDATE order_delivery SET custody=? WHERE order_id=?",value,id);
  }

  private void notify(long id,long shipper,String kind,boolean admin) {
    db.update("INSERT INTO order_notification(order_id,audience,shipper_id,kind) VALUES (?,'SHIPPER',?,?)",id,shipper,kind);
    if (admin) db.update("INSERT INTO order_notification(order_id,audience,kind) VALUES (?,'ADMIN',?)",id,kind);
  }

  private void incident(long id,long holder,String reason,long revision) {
    db.update("""
        INSERT INTO order_dispute(order_id,kind,note,subject_id,fault_role,incident)
        VALUES (?,'DELIVERY_FAULT',?,?,'SHIPPER',?)
        """,id,reason,holder,"parcel-"+id+"-"+revision);
  }

  @Scheduled(fixedDelay=60000)
  @Transactional
  public void alerts() {
    var ids=db.queryForList("""
        SELECT o.id FROM shop_order o JOIN parcel_clock p ON p.order_id=o.id
        WHERE p.stage>p.alert_level ORDER BY o.id LIMIT 200 FOR UPDATE OF o SKIP LOCKED
        """,Long.class);
    for (long id:ids) {
      db.query("""
          UPDATE order_delivery d SET alert_level=p.stage FROM parcel_clock p
          WHERE p.order_id=d.order_id AND d.order_id=? AND p.stage>d.alert_level
          RETURNING d.shipper_id,d.alert_level,d.parcel_revision
          """,r->{
        int level=r.getInt(2);
        notify(id,r.getLong(1),"PARCEL_ALERT_"+level,level>=2);
        if (level==4) incident(id,r.getLong(1),"Quá hạn giao 30 phút chưa giải trình",r.getLong(3));
      },id);
    }
  }
}
