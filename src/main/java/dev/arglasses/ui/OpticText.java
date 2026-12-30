package dev.arglasses.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import dev.arglasses.ARGlasses;

/** 局部字库用于科技终端与脱困提示。离线实例缺少原版语言索引时，从随包词条补齐简中。 */
public final class OpticText {
    private static final class Backup {
        static final java.util.Properties TEXT=read();
        private static java.util.Properties read(){
            var dict=new java.util.Properties();
            try(var in=OpticText.class.getResourceAsStream("/assets/arglasses/lang/zh_cn.json")){
                if(in!=null)try(var reader=new java.io.InputStreamReader(in,java.nio.charset.StandardCharsets.UTF_8)){
                    com.google.gson.JsonParser.parseReader(reader).getAsJsonObject().entrySet()
                        .stream().filter(e->e.getKey().startsWith("smart.arglasses."))
                        .forEach(e->dict.setProperty(e.getKey(),e.getValue().getAsString()));
                }
            }catch(java.io.IOException|RuntimeException ignored){ /* 资源不完整时沿用原版翻译。 */ }
            return dict;
        }
    }
    public static Component face(Component c){return c.copy().withStyle(s->s.withFont(ARGlasses.id("bench")));}
    static Component label(String key,Object... args){
        var base=Component.translatable(key,args);
        if("zh_cn".equals(Minecraft.getInstance().getLanguageManager().getSelected())
                &&base.getString().chars().noneMatch(c->c>=0x4e00&&c<=0x9fff)){
            var pattern=Backup.TEXT.getProperty(key);
            if(pattern!=null)try{return face(Component.literal(String.format(java.util.Locale.ROOT,pattern,args)));}
                catch(java.util.IllegalFormatException ignored){ /* 保留资源包的翻译 */ }
        }
        return face(base);
    }
}
