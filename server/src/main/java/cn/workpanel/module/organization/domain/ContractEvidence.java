package cn.workpanel.module.organization.domain;

import cn.workpanel.core.ApiError;
import java.text.Normalizer;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

/** One document only. Model output is untrusted until both quote and value are grounded. */
public record ContractEvidence(Map<String,Object> fields,Map<String,String> quotes,List<String> warnings) {
    private static final List<String> SIGNALS=List.of("劳动合同","聘用合同","劳务协议","顾问协议","实习协议",
        "聘用协议","劳动协议","用人单位","甲方","乙方","试用期","合同期限","工作岗位","劳动报酬","身份证");
    private static final List<String> NOISE=List.of("增值税发票","发票代码","收银员","合计应付","运单号","快递单号","微信支付凭证","登机牌","菜单");
    public static final List<String> KEYS=List.of("name","gender","phone","idCardNumber","department","team","position",
        "contractTitle","startsOn","endsOn","signedOn","monthlySalary","duties");
    private static final List<String> LABELS=List.of("姓名","性别","手机号","身份证号","部门","组","岗位","合同标题","开始日","到期日","签署日期","月薪（元）","工作职责");
    private static final Pattern DATE=Pattern.compile("([0-9〇零一二三四五六七八九]{4})[年./-]([0-9零一二三四五六七八九十]{1,3})[月./-]([0-9零一二三四五六七八九十]{1,3})日?");
    private static final Pattern TERM=Pattern.compile("(?:合同期限|聘用期限|固定期限|合同期)(?:为|:|共)?([0-9一二三四五六七八九十]{1,3})(年|个月)");
    private static final Pattern SIGNING_DATE=Pattern.compile("(?:签署|签订|签约|签字)(?:日期|时间)[:为]?("+DATE.pattern()+")");
    private static final Pattern MONTHLY_PAY=Pattern.compile(
        "(?:月薪|月(?:基本)?工资|每月(?:基本)?(?:工资|薪酬|薪资)|工资(?:标准)?(?:为|按)每月)"
        +"(?:标准|金额)?[:为=]*(?:人民币)?[¥]?"
        +"((?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]{1,9})(?:\\.[0-9]{1,2})?)元");
    private static String norm(String s){
        return Normalizer.normalize(s,Normalizer.Form.NFKC).replaceAll("[\\p{Z}\\s]+","");
    }
    public static String reject(String text){
        String clean=norm(text);
        if(clean.codePoints().filter(Character::isLetterOrDigit).count()<30)return "未检测到有效文档文字";
        long score=SIGNALS.stream().filter(clean::contains).count();
        if(score==0||score<2&&NOISE.stream().anyMatch(clean::contains))return "未发现员工合同特征";
        return null;
    }
    private static int number(String value){
        int ten=value.indexOf('十');
        if(ten>=0)return (ten==0?1:number(value.substring(0,ten)))*10+number(value.substring(ten+1));
        int n=0;
        for(char c:value.replace('〇','零').toCharArray())n=n*10+(Character.isDigit(c)?c-'0':"零一二三四五六七八九".indexOf(c));
        return n;
    }
    private static LocalDate date(String value){
        var m=DATE.matcher(value);
        if(!m.matches())return null;
        try{return LocalDate.of(number(m.group(1)),number(m.group(2)),number(m.group(3)));}
        catch(DateTimeException ignored){return null;}
    }
    /** Only explicit, non-conflicting amounts and signing dates are suggested from the original. */
    public static Map<String,String> signingFields(String text){
        String source=norm(text);
        var signingDates=new LinkedHashSet<LocalDate>();
        var dates=SIGNING_DATE.matcher(source);
        while(dates.find()){
            var day=date(dates.group(1));
            if(day!=null)signingDates.add(day);
        }
        var salaries=new LinkedHashSet<String>();
        var amounts=MONTHLY_PAY.matcher(source);
        while(amounts.find()){
            String prefix=source.substring(Math.max(0,amounts.start()-8),amounts.start());
            if(prefix.matches(".*试用期(?:间|内|的)?(?:税前|基本)?$"))continue;
            try{salaries.add(EmployeeInput.salary(amounts.group(1)));}
            catch(ApiError ignored){/* An out-of-range amount is left for manual review. */}
        }
        var fields=new LinkedHashMap<String,String>();
        if(signingDates.size()==1){
            var day=signingDates.getFirst();
            if(!day.isAfter(ContractDates.today())&&day.getYear()>0)fields.put("signedOn",day.toString());
        }
        if(salaries.size()==1)fields.put("monthlySalary",salaries.getFirst());
        return fields;
    }
    private static boolean grounded(String key,String value,String quote){
        if(key.equals("phone"))return quote.replace("-","").contains(value.replace("-",""));
        if(key.equals("startsOn")||key.equals("endsOn")||key.equals("signedOn")){
            var dates=DATE.matcher(quote);
            var expected=date(value);
            while(dates.find())if(expected!=null&&expected.equals(date(dates.group())))return true;
            return false;
        }
        if(key.equals("monthlySalary")){
            if(!java.util.regex.Pattern.compile("月薪|工资|薪酬|劳动报酬|基本工资|税前|薪资").matcher(quote).find())return false;
            var numbers=java.util.regex.Pattern.compile("[0-9][0-9,，]*(?:\\.[0-9]{1,2})?").matcher(quote);
            var expected=new java.math.BigDecimal(value);
            while(numbers.find())try{
                var actual=new java.math.BigDecimal(numbers.group().replace(",","").replace("，",""));
                if(actual.compareTo(expected)==0)return true;
            }catch(NumberFormatException ignored){}
            return false;
        }
        return quote.contains(value);
    }
    public static Optional<ContractEvidence> verify(String text,Map<String,Object> response){
        if(!Boolean.TRUE.equals(response.get("isValidEmploymentContract"))
            ||!"EMPLOYMENT_CONTRACT".equals(response.get("documentCategory"))
            ||!(response.get("fields") instanceof Map<?,?> input))return Optional.empty();
        String source=norm(text);
        var result=new ContractEvidence(new LinkedHashMap<>(),new LinkedHashMap<>(),new ArrayList<>());
        for(String key:KEYS){
            if(!(input.get(key) instanceof Map<?,?> field)||!(field.get("value") instanceof String value)||value.isBlank())continue;
            String label=LABELS.get(KEYS.indexOf(key));
            String quote=field.get("evidence") instanceof String q?q.strip():"";
            String v=norm(value);
            if(key.equals("monthlySalary"))try{v=EmployeeInput.salary(v);}
            catch(ApiError e){result.warnings.add(label+"格式无效，已留空");continue;}
            if(v.isEmpty()||quote.isBlank()||quote.length()>4500||!source.contains(norm(quote))||!grounded(key,v,norm(quote))){
                result.warnings.add(label+"缺少原文依据，已留空");continue;
            }
            if(List.of("startsOn","endsOn","signedOn").contains(key)){
                var parsed=date(v);
                if(parsed==null){result.warnings.add(label+"格式无效，已留空");continue;}
                v=parsed.toString();
            }
            result.quotes.put(key,quote);
            if(!(field.get("confidence") instanceof Number n)||n.doubleValue()<.85)result.warnings.add(label+"识别置信度低，请核对");
            result.fields.put(key,switch(key){
                case "phone" -> v.replace("-","");
                case "idCardNumber" -> v.toUpperCase(Locale.ROOT);
                case "startsOn","endsOn","signedOn" -> v;
                case "monthlySalary" -> v;
                default -> value.strip();
            });
        }
        var f=result.fields;
        if(!f.containsKey("name")&&(!f.containsKey("contractTitle")||
            !f.containsKey("phone")&&!f.containsKey("idCardNumber")))return Optional.empty();
        signingFields(text).forEach(f::putIfAbsent);
        if(f.containsKey("phone")&&!f.get("phone").toString().matches("1[3-9]\\d{9}"))result.warnings.add("手机号格式需核对");
        if(f.containsKey("idCardNumber"))try{
            var card=EmployeeIdentity.idCard(f.get("idCardNumber"));
            f.put("age",EmployeeIdentity.age(card));
            String gender=card.charAt(16)%2==0?"女":"男";
            f.putIfAbsent("gender",gender);
            if(!gender.equals(f.get("gender")))result.warnings.add("性别与身份证不一致");
        }catch(ApiError e){result.warnings.add(e.getMessage());}
        if(f.containsKey("startsOn")){
            LocalDate start=LocalDate.parse(f.get("startsOn").toString());
            var m=TERM.matcher(source);
            if(!f.containsKey("endsOn")&&m.find()){
                int count=number(m.group(1));
                if(count>0&&count<=120){
                    f.put("endsOn",start.plusMonths("年".equals(m.group(2))?count*12L:count).minusDays(1).toString());
                    result.warnings.add("已按期限推算，请复核");
                }
            }
            if(f.containsKey("endsOn")&&LocalDate.parse(f.get("endsOn").toString()).isBefore(start))
                result.warnings.add("到期日早于开始日");
        }
        if(f.containsKey("signedOn")){
            var signed=LocalDate.parse(f.get("signedOn").toString());
            if(signed.isAfter(LocalDate.now(ZoneId.of("Asia/Shanghai"))))result.warnings.add("签署日期晚于今天");
            if(f.containsKey("endsOn")&&signed.isAfter(LocalDate.parse(f.get("endsOn").toString())))result.warnings.add("签署日期晚于到期日");
        }
        return Optional.of(result);
    }
}
