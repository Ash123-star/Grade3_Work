package cn.workpanel.module.organization.infrastructure;

import cn.workpanel.core.ApiError;
import cn.workpanel.module.aiwork.infrastructure.ParserProcess;
import cn.workpanel.module.attachment.application.BinaryFiles;
import cn.workpanel.shared.application.AiFilePolicy;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Do not reconstruct a signed document from OCR text. Render the original or fail the transaction. */
@Component
public class ContractPdfRenderer {
    private final ParserProcess parser;
    private final Path sandbox,office;
    private final Semaphore capacity=new Semaphore(1);
    public ContractPdfRenderer(ParserProcess parser,@Value("${app.ai-parser-sandbox}")String sandbox,
            @Value("${app.contract-office:/usr/bin/soffice}")String office){
        this.parser=parser;this.sandbox=Path.of(sandbox);this.office=Path.of(office);
    }
    public byte[] render(String mime,byte[] bytes){
        if(!capacity.tryAcquire())throw new ApiError(503,"CONVERSION_BUSY","正在生成其他合同，请稍后重试");
        try{
            byte[] result=switch(mime){
                case "image/jpeg","image/png" -> scan(bytes);
                case "image/webp" -> convert(bytes,"webp");
                case "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> convert(bytes,"docx");
                default -> throw new ApiError(415,"PDF_UNAVAILABLE","请补充有效的签署件");
            };
            if(result.length>BinaryFiles.MAX_BYTES)throw failed();
            parser.checkContract(result);
            return result;
        }catch(IOException e){throw failed();}
        finally{capacity.release();}
    }
    private byte[] scan(byte[] bytes)throws IOException{
        AiFilePolicy.imageDimensions(bytes);
        try(var doc=new PDDocument();var output=new ByteArrayOutputStream()){
            var image=ImageIO.read(new ByteArrayInputStream(bytes));
            if(image==null)throw failed();
            var page=new PDPage(image.getWidth()>image.getHeight()?
                new PDRectangle(PDRectangle.A4.getHeight(),PDRectangle.A4.getWidth()):PDRectangle.A4);
            doc.addPage(page);
            float w=page.getMediaBox().getWidth(),h=page.getMediaBox().getHeight();
            float scale=Math.min(w/image.getWidth(),h/image.getHeight());
            float iw=image.getWidth()*scale,ih=image.getHeight()*scale;
            try(var content=new PDPageContentStream(doc,page)){
                content.drawImage(LosslessFactory.createFromImage(doc,image),(w-iw)/2,(h-ih)/2,iw,ih);
            }
            doc.save(output);return output.toByteArray();
        }
    }
    private byte[] convert(byte[] bytes,String extension)throws IOException{
        if(!Files.isExecutable(sandbox)||!Files.isExecutable(office))
            throw new ApiError(503,"CONVERSION_UNAVAILABLE","合同转换服务不可用，原件已保留，请稍后重试");
        Path dir=Files.createTempDirectory("contract-render-");Process child=null;
        try{
            Path source=dir.resolve("signed."+extension),pdf=dir.resolve("signed.pdf");
            Files.write(source,bytes);
            var builder=new ProcessBuilder(sandbox.toString(),"--isolated-network",office.toString(),"--headless","--norestore","--nodefault",
                "-env:UserInstallation="+dir.resolve("profile").toUri(),"--convert-to","pdf","--outdir",dir.toString(),source.toString());
            builder.directory(dir.toFile()).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
            builder.environment().clear();builder.environment().putAll(Map.of("HOME",dir.toString(),"TMPDIR",dir.toString(),"PATH","/usr/bin:/bin","LANG","C.UTF-8"));
            child=builder.start();
            if(!child.waitFor(30,TimeUnit.SECONDS)||child.exitValue()!=0||!Files.isRegularFile(pdf,LinkOption.NOFOLLOW_LINKS)
                    ||Files.size(pdf)>BinaryFiles.MAX_BYTES)throw failed();
            return Files.readAllBytes(pdf);
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw failed();}
        finally{
            if(child!=null&&child.isAlive()){child.descendants().forEach(ProcessHandle::destroyForcibly);child.destroyForcibly();}
            try(var paths=Files.walk(dir)){
                for(var path:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(path);
            }
        }
    }
    private static ApiError failed(){return new ApiError(422,"CONTRACT_CONVERSION_FAILED","无法生成完整 PDF，未切换合同版本");}
}
