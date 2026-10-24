package cn.campus.secondhand;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import java.io.IOException;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;

@RestController
public class PlatformInformationController {
    public record Entry(String id,String title,String publishedOn,List<String> paragraphs) {}
    public record Information(String revision,String title,String publisher,List<Entry> rules,List<Entry> announcements) {}
    public record Result(int code,String message,Information data) {}
    private final Information information;

    public PlatformInformationController(ObjectMapper mapper) throws IOException {
        try(var input=new ClassPathResource("platform-information.json").getInputStream()) {
            information=validate(mapper.copy().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(input,Information.class));
        }
    }

    @GetMapping("/api/platform-information")
    public ResponseEntity<Result> information() {
        return ResponseEntity.ok().header("Cache-Control","no-cache").body(new Result(0,"success",information));
    }

    static Information validate(Information value) {
        if(value==null)throw new IllegalArgumentException("Missing public information");
        text(value.revision(),40);text(value.title(),120);text(value.publisher(),120);
        entries(value.rules());entries(value.announcements());
        return new Information(value.revision(),value.title(),value.publisher(),immutable(value.rules()),immutable(value.announcements()));
    }
    private static List<Entry> immutable(List<Entry> entries) {
        return entries.stream().map(entry->new Entry(entry.id(),entry.title(),entry.publishedOn(),List.copyOf(entry.paragraphs()))).toList();
    }
    private static void entries(List<Entry> entries) {
        if(entries==null||entries.isEmpty()||entries.size()>50)throw new IllegalArgumentException("Invalid public entry count");
        var ids=new HashSet<String>();
        for(var entry:entries) {
            if(entry==null||entry.id()==null||!entry.id().matches("[a-z][a-z0-9-]{0,63}")||!ids.add(entry.id()))throw new IllegalArgumentException("Invalid or duplicate public entry identifier");
            text(entry.title(),120);text(entry.publishedOn(),10);
            if(!LocalDate.parse(entry.publishedOn()).toString().equals(entry.publishedOn()))throw new IllegalArgumentException("Invalid public entry date");
            if(entry.paragraphs()==null||entry.paragraphs().isEmpty()||entry.paragraphs().size()>20)throw new IllegalArgumentException("Invalid public paragraph count");
            entry.paragraphs().forEach(paragraph->text(paragraph,2000));
        }
    }
    private static void text(String value,int maximum) {
        if(value==null||value.isBlank()||value.length()>maximum)throw new IllegalArgumentException("Invalid public text");
    }
}
