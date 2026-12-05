package vn.moc.catalogimport;
import com.fasterxml.jackson.databind.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.*;
import vn.moc.common.ApiException;
import vn.moc.catalog.ProductDescription;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PublishValidationTest {
 final ObjectMapper mapper=new ObjectMapper().findAndRegisterModules();
 com.fasterxml.jackson.databind.node.ObjectNode sample() throws Exception {
   return ImportIntegrationTest.preparedSample(mapper).get(0);
 }
 @Test void allFiftyEnrichedRowsPassIncludingLongIngredients() throws Exception {
   var parser = new JsonlPreviewParser(mapper);
   var rows = parser.parse(ImportIntegrationTest.preparedSampleBytes(mapper));
   assertThat(rows).hasSize(50).allMatch(ImportModels.PreviewRow::valid);
   var longIngredients = sample().put("ingredients", "Aqua, ".repeat(1000));
   assertThat(parser.parse(longIngredients.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)))
       .allMatch(ImportModels.PreviewRow::valid);
 }
 @Test void everyRequiredFieldMissingOrNullOrWrongTypeIsRejected() throws Exception {
   var validator=new DraftPayloadValidator();
   for(String field:List.of("sku","name","description","skins","needs_text","ingredients","bottle","image_url","price_vnd","stock")) {
     var p=sample();p.remove(field);assertThat(validator.errors(p)).anyMatch(e->e.startsWith(field));
     p=sample();p.putNull(field);assertThat(validator.errors(p)).anyMatch(e->e.startsWith(field));
   }
   var p=sample();p.put("stock",0);assertThat(validator.errors(p)).isEmpty();
   p.put("stock",1.5);assertThat(validator.errors(p)).anyMatch(e->e.startsWith("stock"));
   p=sample();p.put("image_url","javascript:alert(1)");assertThat(validator.errors(p)).isNotEmpty();
 }
 @Test void invalidFileDoesNotPersistPreviewEvenWithValidSibling() throws Exception {
   var repo=mock(ImportRepository.class);var service=new ImportService(new JsonlPreviewParser(mapper),repo);
   var p=sample();p.remove("stock");
   var result=service.preview(1,(sample().toString()+"\n"+p.toString()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
   assertThat(result.invalidRows()).isEqualTo(1);verifyNoInteractions(repo);
 }
 @Test void oldInvalidPreviewCannotBypassUsingSkipTrue() throws Exception {
   var repo=mock(ImportRepository.class);var service=new ImportService(new JsonlPreviewParser(mapper),repo);
   var preview=new ImportModels.Preview("batch",2,1,1,java.time.OffsetDateTime.now().plusHours(1),List.of());
   when(repo.batch("batch",true)).thenReturn(new ImportRepository.StoredBatch(1,"PREVIEW",preview.expiresAt(),preview,null));
   assertThatThrownBy(()->service.confirm(1,"batch",true)).isInstanceOf(ApiException.class);
   verify(repo,never()).insertDraft(anyLong(),anyString(),any());
 }
 @Test void importedDraftReturnsExistingProductWithoutInsert() {
   var db=mock(JdbcTemplate.class);var service=new DraftPublishService(db,mapper,new DraftPayloadValidator(),new ProductDescription());
   when(db.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<Object>>any(),eq(5L))).thenAnswer(inv->{
      RowMapper<?> rm=inv.getArgument(1);var rs=mock(java.sql.ResultSet.class);
      when(rs.getString(1)).thenReturn("IMPORTED");when(rs.getObject(2,Long.class)).thenReturn(99L);
      return List.of(rm.mapRow(rs,0));
   });
   var result=service.publish(5,false);assertThat(result.productId()).isEqualTo(99);assertThat(result.alreadyImported()).isTrue();
   verify(db,never()).update(anyString(),any(Object[].class));
 }
}
