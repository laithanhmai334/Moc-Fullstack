package vn.moc.catalogimport;
import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.*;
import vn.moc.common.ApiException;
import vn.moc.catalog.ProductDescription;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class DraftEditTest {
 final ObjectMapper mapper=new ObjectMapper();
 @Test void refusesSourceAndStatusChanges() throws Exception {
  var db=mock(JdbcTemplate.class);var service=new DraftPublishService(db,mapper,new DraftPayloadValidator(),new ProductDescription());
  for(String key:List.of("source","source_key","status","product_id","skin_labels")) {
   assertThatThrownBy(()->service.edit(1,mapper.readTree("{\""+key+"\":\"x\"}"))).isInstanceOf(ApiException.class);
  }
  verifyNoInteractions(db);
 }
 @Test void refusesEditsAfterPublishing() throws Exception {
  var db=mock(JdbcTemplate.class);var service=new DraftPublishService(db,mapper,new DraftPayloadValidator(),new ProductDescription());
  when(db.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<Object>>any(),eq(1L))).thenAnswer(inv->{
   RowMapper<?> rm=inv.getArgument(1);var rs=mock(java.sql.ResultSet.class);
   when(rs.getString(1)).thenReturn("IMPORTED");when(rs.getObject(2,Long.class)).thenReturn(8L);
   return List.of(rm.mapRow(rs,0));
  });
  assertThatThrownBy(()->service.edit(1,mapper.readTree("{\"stock\":0}"))).isInstanceOf(ApiException.class);
  verify(db,never()).update(anyString(),any(Object[].class));
 }
 @Test void savesIncompleteDraftWithoutLosingSourceAndAllowsZeroStock() throws Exception {
  var db=new JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource("jdbc:h2:mem:editdraft;MODE=PostgreSQL;DB_CLOSE_DELAY=-1","sa",""));
  db.execute("CREATE TABLE product_import_item(id BIGINT PRIMARY KEY,source VARCHAR,source_key VARCHAR,status VARCHAR,product_id BIGINT,created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,payload JSONB)");
  db.update("INSERT INTO product_import_item(id,source,source_key,status,payload) VALUES(1,'test','key','DRAFT',CAST(? AS JSONB))", "{\"source\":\"test\",\"source_key\":\"key\",\"brand\":\"Original\"}");
  var service=new DraftPublishService(db,mapper,new DraftPayloadValidator(),new ProductDescription());
  var result=service.edit(1,mapper.readTree("{\"stock\":0,\"price_vnd\":null,\"name\":\"Edited\"}"));
  assertThat(result.payload().path("stock").asInt()).isZero();
  assertThat(result.payload().path("brand").asText()).isEqualTo("Original");
  assertThat(result.sourceKey()).isEqualTo("key");
  assertThat(result.payload().path("name").asText()).isEqualTo("Edited");
  assertThat(result.status()).isEqualTo("DRAFT");
 }
}
