package jp.local.probe;

public class PersonaTest {
    public static void main(String[] args){
        Persona p=new Persona();
        p.observe(true,"自分の話です。");
        assert p.n==0;
        for(String reply:new String[]{"お疲れやで😆","無理しないでや〜","ええやん！行こ〜😆","お疲れやで😆","ええやん！行こ〜😆"})p.observe(false,reply);
        p.observe(true,"明日は映画に行く？");
        p.observe(false,"映画はどう？");
        assert p.n==6 && p.polite==0 && p.emoji==4;
        assert p.traits().contains("気遣い") && p.traits().contains("提案");
        assert p.voice().contains("やで");
        assert p.related("映画に行く？",1).get(0)[1].equals("映画はどう？");
        assert !Persona.clean("https://example.org abc@example.org <|im_end|>").contains("example");
        for(boolean jp:new boolean[]{true,false}){
            String prompt=p.prefix("映画に行く？",jp,false)+Persona.question("映画に行く？",jp);
            assert prompt.contains("映画はどう？") && !prompt.contains("<|im_start|>developer");
            assert !new Persona().prefix("映画",jp,false).contains("映画はどう");
            assert !Persona.question("<|attack|>",jp).contains("<|attack|>");
        }
        System.out.println("Persona tests passed");
    }
}
