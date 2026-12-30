package com.adrielmusic.app.data

const val ANIME_RAP = "Rap de anime"

private fun phrases(text: String) = text.split(',').map { " ${it.trim()} " }

/** Quem faz rap de anime. Quase todos fazem também de jogos e heróis: por isso o título ainda precisa falar de um anime. */
private val artists = phrases(
    "7 minutoz,anirap,mhrap,enygma,m4rkim,henrique mendonca,kaito rapper,basara,pejota10,wlo,vg beats,tk raps,tauz,okabe,lexclash,novatroop,flash beats,secondtime,ishida,chrono rapper," +
        "daarui,duelista,gabriza,sting raps,iron master,vmz,jkz,sidney scaccio,player tauz,yondax,sotam,anime rap,rap de anime,animes rap," +
        "rustage,shofu,none like joshua,gameboyjones,daddyphatsnaps,divide music,dizzyeight,shwabadi,fabvl,cam steady,breeton boi,connor quest,mcgwire,khantrast",
)

/** Animes e personagens cujo nome não costuma querer dizer outra coisa. */
private val clear = phrases(
    "anime,animes,otaku,shounen,naruto,boruto,shippuden,uchiha,uzumaki,hokage,hokages,sharingan,rinnegan,akatsuki,sasuke,itachi,obito,madara,kakashi,hatake,minato namikaze,jiraiya,tsunade,orochimaru," +
        "hinata hyuga,neji,rock lee,gaara,kisame,deidara,sasori,hidan,konan,nagato,hashirama,tobirama,zabuza,might guy,maito gai,shikamaru,kurama,jinchuuriki,itachi uchiha," +
        "one piece,luffy,zoro,roronoa,sanji,usopp,nico robin,portgas,barba branca,barba negra,kaido,katakuri,doflamingo,donquixote,mihawk,shichibukai,yonkou,mugiwara,mugiwaras,gol d roger,dracule,tony tony chopper," +
        "dragon ball,dragonball,goku,kakaroto,kakarot,vegeta,gohan,trunks,kuririn,freeza,majin boo,majin buu,broly,bardock,jiren,saiyajin,saiyajins,super saiyan,gogeta,vegetto," +
        "kimetsu,kimetsu no yaiba,demon slayer,tanjirou,tanjiro,nezuko,zenitsu,inosuke,rengoku,kyojuro,giyu,tomioka,shinobu kocho,muzan,akaza,kokushibou,kokushibo,douma,gyutaro,tengen,uzui,sanemi,obanai,muichiro,yoriichi,hashira,hashiras," +
        "jujutsu,jujutsu kaisen,gojo,satoru gojo,sukuna,ryomen,itadori,megumi fushiguro,fushiguro,nobara,suguru geto,mahito,jogo jujutsu,yuta okkotsu,okkotsu,toji,nanami kento,maki zenin,mahoraga," +
        "attack on titan,shingeki no kyojin,shingeki,eren,eren jaeger,eren yeager,mikasa,levi ackerman,ackerman,armin,reiner braun," +
        "tokyo ghoul,kaneki,ken kaneki,touka,death note,ryuk,light yagami,yagami," +
        "my hero academia,boku no hero,bakugou,bakugo,deku,midoriya,todoroki,dabi,shigaraki,all might,endeavor boku," +
        "hunter x hunter,hunterxhunter,killua,hisoka,kurapika,meruem,chrollo,gon freecss,netero," +
        "bleach anime,ichigo kurosaki,kurosaki,aizen,byakuya,kenpachi,zangetsu,ulquiorra,grimmjow,shinigami,yhwach," +
        "nanatsu no taizai,sete pecados capitais,meliodas,escanor,zeldris,estarossa," +
        "black clover,yami sukehiro,fairy tail,natsu dragneel,natsu,gray fullbuster,zeref,jellal," +
        "fullmetal alchemist,edward elric,elric,one punch man,one punch,saitama,garou,genos,tatsumaki,mob psycho,shigeo kageyama," +
        "tokyo revengers,mikey sano,draken,takemichi,baji keisuke,kisaki tetta,izana kurokawa," +
        "chainsaw man,denji,makima,hayakawa aki,blue lock,isagi,bachira,nagi seishiro,itoshi rin,itoshi sae,barou," +
        "solo leveling,sung jinwoo,jinwoo,jin woo,vinland saga,thorfinn,askeladd,berserk guts,berserk,griffith berserk," +
        "haikyuu,hinata shoyo,kageyama tobio,kuroko no basket,kuroko,aomine,kagami taiga,akashi seijuro,hajime no ippo,slam dunk anime,captain tsubasa,super campeoes," +
        "code geass,lelouch,evangelion,shinji ikari,cowboy bebop,spike spiegel,samurai champloo,yu yu hakusho,yusuke urameshi,urameshi,hiei,kurama yoko,toguro,inuyasha,sesshomaru," +
        "cavaleiros do zodiaco,saint seiya,seiya,ikki de fenix,sailor moon,sakura card captors,yu gi oh,yugioh,digimon,shaman king,rurouni kenshin,samurai x," +
        "jojo bizarre adventure,jojos bizarre adventure,jojo no kimyou,jotaro,joestar,giorno,dio brando,josuke,jolyne," +
        "akame ga kill,sword art online,kirito,re zero,natsuki subaru,no game no life,overlord anime,ainz ooal gown,that time i got reincarnated,tensei shitara,rimuru,mushoku tensei,tate no yuusha,naofumi," +
        "shigatsu wa kimi no uso,arima kousei,noragami,yato,ao no exorcist,blue exorcist,rin okumura,soul eater,seraph of the end,owari no seraph,mirai nikki,yuno gasai,another anime,parasyte,kiseijuu," +
        "the promised neverland,dr stone,ishigami senku,senku,fire force,enen no shouboutai,shinra kusakabe,dororo,hyakkimaru,baki hanma,hanma baki,hanma,yujiro hanma,kengan ashura,record of ragnarok,shuumatsu no valkyrie," +
        "hells paradise,jigokuraku,gabimaru,dandadan,okarun,kaiju no 8,frieren,oshi no ko,spy x family,bungou stray dogs,dazai osamu,assassination classroom,koro sensei,classroom of the elite,ayanokoji,wind breaker anime,sakamoto days,kagurabachi,gachiakuta",
)

/** Também são nomes ou palavras comuns: só valem quando já se sabe que a música é um rap de personagem. */
private val doubtful = phrases(
    "bleach,pain,tobi,minato,sakura,hinata,nami,robin,chopper,brook,franky,ace,sabo,shanks,buggy,crocodile,law,boa hancock,enel,big mom,barba,roger,gear 5,piccolo,cell,black goku,yamcha," +
        "shinobu,mitsuri,gyomei,megumi,geto,nanami,yuta,maki,choso,levi,erwin,hange,armin,reiner,zeke,annie,light,kira,l,gon,leorio,ichigo,rukia,urahara,ban,king,gowther,merlin,asta,yuno,yami,julius,natsu,erza," +
        "edward,mustang,garou,mikey,baji,kazutora,chifuyu,izana,sanzu,aki,power,pochita,nagi,rin,sae,reo,chigiri,kunigami,guts,griffith,jojo,dio,subaru,baki,all for one,stain,hawks,endeavor,kurama,yusuke,shinji,akame,gilgamesh,monster anime",
)

private fun List<String>.anyIn(text: String) = any { it in text }

/**
 * Se a música é um rap sobre um anime. Exige as duas coisas: o título (ou o álbum) falar de um anime e haver sinal de
 * rap, no título ("Rap do Zoro", "Tipo Luffy"), no artista ou no gênero. Aberturas de anime e raps de jogos ficam de fora.
 */
internal fun isAnimeRap(title: String, artist: String, album: String, genre: String): Boolean {
    val name = " ${comparable(title)} "
    val whole = "$name ${comparable(album)} "
    val sure = " rap " in name || " raps " in name || name.startsWith(" tipo ") || name.startsWith(" vibe ") || " nerd hits " in name || artists.anyIn(" ${comparable(artist)} ")
    if (sure) return clear.anyIn(whole) || doubtful.anyIn(name)
    return (genre == "Rap" || genre == "Trap") && clear.anyIn(name)
}

internal fun Song.isAnimeRap() = isAnimeRap(title, artist, album, genre)

/** O rap de anime é de cada música, e não do artista: para as outras dele, vale só "Rap". */
internal fun artistWide(genre: String) = if (genre == ANIME_RAP) "Rap" else genre
