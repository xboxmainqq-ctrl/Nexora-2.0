package ru.nexora.gameplay.donorgear;

import java.nio.file.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.util.*;

final class GearSigner {
    private final byte[] key;
    GearSigner(byte[] key){if(key==null||key.length!=32)throw new IllegalArgumentException("Invalid signing key");this.key=key.clone();}
    static GearSigner load(Path file)throws IOException{
        Files.createDirectories(file.getParent());
        if(!Files.exists(file)){
            byte[] generated=new byte[32];new SecureRandom().nextBytes(generated);
            Path tmp=Files.createTempFile(file.getParent(),"gear-key-",".tmp");
            try{
                Files.write(tmp,generated,StandardOpenOption.TRUNCATE_EXISTING);
                try{Files.setPosixFilePermissions(tmp,java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));}catch(UnsupportedOperationException ignored){}
                try(FileChannel c=FileChannel.open(tmp,StandardOpenOption.WRITE)){c.force(true);}
                Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE);
            }finally{Files.deleteIfExists(tmp);}
        }
        byte[] raw=Files.readAllBytes(file);
        if(raw.length!=32)throw new IOException("Gear signing key is invalid; recover existing key, never replace it");
        return new GearSigner(raw);
    }
    private byte[] mac(String sku,UUID serial){
        try{
            Mac hmac=Mac.getInstance("HmacSHA256");hmac.init(new SecretKeySpec(key,"HmacSHA256"));
            return hmac.doFinal(("NEXORA-GEAR-1|"+sku+"|"+serial).getBytes(StandardCharsets.UTF_8));
        }catch(GeneralSecurityException e){throw new IllegalStateException("Gear signer unavailable",e);}
    }
    String sign(String sku,UUID serial){return Base64.getUrlEncoder().withoutPadding().encodeToString(mac(sku,serial));}
    boolean verify(String sku,UUID serial,String signature){
        if(sku==null||serial==null||signature==null||signature.length()!=43)return false;
        try{return MessageDigest.isEqual(mac(sku,serial),Base64.getUrlDecoder().decode(signature));}
        catch(IllegalArgumentException ex){return false;}
    }
}
