package com.example.nickbar.desktop;
import java.util.*;
import java.nio.file.*;
import java.util.regex.*;
public class DesktopStringsTest{
 static int assertions=0;
 static void eq(Object actual,Object expected){
  assertions++;
  if(!Objects.equals(actual,expected))throw new AssertionError(actual+" != "+expected);
 }
 public static void main(String[] args) throws Exception{
  eq(DesktopStrings.languageCode("system",Locale.forLanguageTag("pt-BR")),"pt");
  eq(DesktopStrings.languageCode("system",Locale.FRANCE),"fr");
  eq(DesktopStrings.languageCode("system",Locale.forLanguageTag("es-MX")),"es");
  eq(DesktopStrings.languageCode("system",Locale.JAPAN),"en");
  eq(DesktopStrings.languageCode("es",Locale.US),"es");
  eq(DesktopStrings.text("en","Músicas"),"Songs");
  eq(DesktopStrings.text("pt","Músicas"),"Músicas");
  eq(DesktopStrings.text("es","Configurações"),"Ajustes");
  eq(DesktopStrings.text("fr","Fornecido por LRCLIB"),"Fourni par LRCLIB");
  eq(DesktopStrings.text("en","{0} músicas",2),"2 songs");
  eq(DesktopStrings.text("pt","{0} faixa",1),"1 faixa");
  eq(DesktopStrings.text("fr","Conta · {0}","$"+"{0}"),"Compte · $"+"{0}");
  eq(DesktopStrings.text("en","Exportado: "),"Exported: ");
  eq(DesktopStrings.text("en","MISSING KEY"),"MISSING KEY");
  eq(DesktopStrings.message("en","Desativado"),"Off");
  eq(DesktopStrings.message("fr","Connecting to Discord…"),"Connexion à Discord…");
  eq(DesktopStrings.message("pt","No results."),"Nenhum resultado.");
  eq(DesktopStrings.message("es","Exported: test.wav"),"Exportado: test.wav");
  eq(DesktopStrings.message("fr","Could not connect (HTTP 403)."),"Connexion impossible (HTTP 403).");
  eq(DesktopStrings.message("en","Unexpected system detail"),"Unexpected system detail");
  eq(DesktopStrings.locale("pt"),Locale.forLanguageTag("pt-BR"));
  Set<String> all=null;
  Pattern placeholder=Pattern.compile("\\{\\d+\\}");
  for(String code:List.of("en","es","fr")){
   Set<String> keys=new HashSet<>();
   for(String line:Files.readAllLines(Path.of("desktop/src/main/resources/i18n/"+code+".tsv"))){
    String[] parts=line.split("\t",-1);
    eq(parts.length,2);
    eq(keys.add(parts[0]),true);
    eq(placeholder.matcher(parts[0]).results().map(MatchResult::group).collect(java.util.stream.Collectors.toSet()),
       placeholder.matcher(parts[1]).results().map(MatchResult::group).collect(java.util.stream.Collectors.toSet()));
    eq(DesktopStrings.text(code,parts[0]),parts[1]);
   }
   if(all==null)all=keys;else eq(keys,all);
  }
  System.out.println("PASS: "+assertions+" assertions; "+all.size()+" catalog entries per language.");
 }
}
