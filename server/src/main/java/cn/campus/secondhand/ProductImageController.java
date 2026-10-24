package cn.campus.secondhand;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api")
@CrossOrigin
public class ProductImageController {
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(ProductImageController.class);
    private final JdbcTemplate db;
    private final ApiController api;
    private final Path root;

    public ProductImageController(JdbcTemplate db, ApiController api,
            @Value("${market.upload-directory}") String directory) {
        this.db=db; this.api=api; this.root=Path.of(directory).toAbsolutePath().normalize();
    }

    @PostMapping("/products/{id}/images")
    @Transactional
    public Map<String,Object> upload(@RequestHeader(value="Authorization",required=false) String auth,
            @PathVariable long id,@RequestParam("file") MultipartFile file) throws IOException {
        long owner=api.authenticatedMember(auth);
        List<Map<String,Object>> products=db.queryForList("SELECT id FROM sh_product WHERE id=? AND seller_id=? AND status='ON_SALE' AND deleted=0 FOR UPDATE",id,owner);
        if(products.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"商品不存在或无权上传");
        if(db.queryForList("SELECT id FROM sh_product_image WHERE product_id=? AND deleted=0 FOR UPDATE",id).size()>=4)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"每件商品最多 4 张图片");
        BufferedImage image=decodeImage(file);
        Files.createDirectories(root);
        String imageId=UUID.randomUUID().toString(); Path target=root.resolve(imageId+".png");
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCompletion(int status) {
                if(status!=STATUS_COMMITTED)try{Files.deleteIfExists(target);}
                catch(IOException exception){log.warn("商品图片事务回滚后文件清理失败，imageId={}",imageId,exception);}
            }
        });
        try {
            if(!ImageIO.write(image,"png",target.toFile())) throw new IOException("PNG encoder unavailable");
            db.update("INSERT INTO sh_product_image(id,product_id,owner_id) VALUES (?,?,?)",imageId,id,owner);
            api.auditProductImage(owner,"PRODUCT_IMAGE_UPLOAD",id,imageId);
        } catch(Exception exception) {
            try{Files.deleteIfExists(target);}catch(IOException cleanup){exception.addSuppressed(cleanup);}
            throw exception;
        }
        return ok(Map.of("id",imageId,"url","/api/product-images/"+imageId));
    }

    @GetMapping("/products/{id}/images")
    public Map<String,Object> images(@PathVariable long id) {
        return ok(db.queryForList("SELECT i.id,CONCAT('/api/product-images/',i.id) AS url FROM sh_product_image i JOIN sh_product p ON p.id=i.product_id WHERE p.id=? AND i.deleted=0 AND p.deleted=0 AND p.status='ON_SALE' ORDER BY i.create_time,i.id",id));
    }

    @GetMapping("/product-images/{id}")
    public ResponseEntity<FileSystemResource> image(@PathVariable String id) {
        if(!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Integer count=db.queryForObject("SELECT COUNT(*) FROM sh_product_image i JOIN sh_product p ON p.id=i.product_id WHERE i.id=? AND i.deleted=0 AND p.deleted=0 AND p.status='ON_SALE'",Integer.class,id);
        Path target=root.resolve(id+".png");
        if(count==0 || !Files.isRegularFile(target)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).header("X-Content-Type-Options","nosniff").body(new FileSystemResource(target));
    }
    @DeleteMapping("/products/{productId}/images/{imageId}") @Transactional
    public Map<String,Object> delete(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long productId,@PathVariable String imageId) {
        long owner=api.authenticatedMember(auth);
        if(db.queryForList("SELECT id FROM sh_product WHERE id=? AND seller_id=? AND deleted=0 AND status='ON_SALE' FOR UPDATE",productId,owner).isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"商品不存在或无权修改");
        if(db.update("UPDATE sh_product_image SET deleted=1 WHERE id=? AND product_id=? AND owner_id=? AND deleted=0",imageId,productId,owner)!=1) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"图片不存在或已删除");
        api.auditProductImage(owner,"PRODUCT_IMAGE_DELETE",productId,imageId);
        return ok(true);
    }
    static BufferedImage decodeImage(MultipartFile file) throws IOException {
        if(file.isEmpty() || file.getSize()>5*1024*1024) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"图片须为 1 字节至 5 MB");
        BufferedImage image;
        try(ImageInputStream input=ImageIO.createImageInputStream(file.getInputStream())) {
            Iterator<ImageReader> readers=ImageIO.getImageReaders(input);
            if(!readers.hasNext()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"仅支持真实 PNG 或 JPEG 图片");
            ImageReader reader=readers.next();
            try {
                if(!List.of("png","jpeg","jpg").contains(reader.getFormatName().toLowerCase())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"仅支持 PNG 或 JPEG");
                reader.setInput(input);
                int width=reader.getWidth(0),height=reader.getHeight(0);
                if(width<1 || height<1 || width>4096 || height>4096 || (long)width*height>16000000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"图片尺寸不能超过 4096，像素总数不能超过 1600 万");
                image=reader.read(0);
            } finally { reader.dispose(); }
        } catch(IOException exception) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"图片无法解码",exception); }
        return image;
    }
    private Map<String,Object> ok(Object data) { return Map.of("code",0,"message","ok","data",data); }
}
