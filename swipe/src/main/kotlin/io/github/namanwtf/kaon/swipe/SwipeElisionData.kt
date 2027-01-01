/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

// Written by tools/dicts/swipe_elisions.py from Mozilla Common Voice (CC0 1.0); do not edit by hand.

/** The word lists of [SwipeElisions], per dictionary language. */
internal object SwipeElisionData {
    /** language -> (head, offset, the words it takes: null for every word but [NEVER]). */
    val HEADS: Map<String, List<Triple<String, Int, String?>>> = mapOf(
        "fr" to listOf(
            Triple("l", -20, null),
            Triple("d", -35, null),
            Triple(
                "s", -33,
                "abaisse abaisser abandonne abandonner abat abattent abattit abattre abonner abreuver abrite abriter " +
                "absente absenter abstenir abstiennent abstient accentue accentuent acclimater accommode accompagna " +
                "accompagnait accompagnant accompagne accompagnent accompagner accomplir accomplit accorde accordent " +
                "accorder accoupler accrochant accroche accrochent accrocher accroissent accroit accroît accroître " +
                "accumule accumulent accumuler accuse accusent accélère accélèrent acharne acharner acheter acheva " +
                "achevait achever achète achève achèvent achèvera acquiert acquitte acquitter active activent adaptant " +
                "adapte adaptent adapter additionner adjoint adjuge administre administrer adonne adonnent adonner " +
                "adoucit adressa adressait adressant adresse adressent adresser affaiblir affaiblit affaire affiche " +
                "affichent afficher affine affirma affirmait affirmant affirme affirment affirmer affranchir " +
                "affranchit affrontaient affrontant affronte affrontent affronter affronteront agenouille agenouiller " +
                "aggrave aggravent aggraver agir agira agirait agissait agissant agisse agit agitait agite agitent " +
                "agiter agrandir agrandit agrippe aide aider aime aiment aimer ajouta ajoutaient ajoutait ajoute " +
                "ajoutent ajouter ajuste ajuster aligne alignent aligner alimentant alimente alimentent alimenter " +
                "aliéner alliant allie allient allier allonge allongeant allongent allonger allume allument allumer " +
                "altère amender amoindrir amorce amplifie amusaient amusait amusant amuse amusent amuser améliore " +
                "améliorent améliorer ancre animait anime animent annonce annoncent annonçait annule apaise apaiser " +
                "apercevoir apercevra aperçoit aperçoivent aperçut apparente apparentent apparenter appauvrit appela " +
                "appelaient appelait appeler appelle appellent appellera appelleront appliqua appliquaient appliquait " +
                "appliquant applique appliquent appliquer appliquera apprend approcha approchait approchant approche " +
                "approchent approcher approprie approprier approvisionne approvisionner apprécie apprécient apprécier " +
                "apprêtaient apprêtait apprête apprêtent appuie appuient appuya appuyaient appuyait appuyant appuyer " +
                "armer arrache arrachent arrange arrangent arranger arrangera arrêta arrêtaient arrêtait arrêtant " +
                "arrête arrêtent arrêter arrêtera arrêteront arrêtèrent articule articulent asseoir asseyait asseyant " +
                "assied assimile assit associant associe associent associer assoient assoit assombrir assombrit assura " +
                "assurait assurant assure assurent assurer assèche assécher attacha attachait attache attachent " +
                "attacher attachera attaqua attaquant attaque attaquent attaquer attarde attarder attelle attend " +
                "attendaient attendait attendre attira attire attirer attribue attribuer atténue auto autorise avance " +
                "avancent avancer avança avançaient avançait avançant aventure aventurent aventurer avoue avouent " +
                "avouer avère avèrent avéra avérait avérer efface effacent effacer effectua effectuait effectuant " +
                "effectue effectuent effectuer effectuera effondra effondre effondrent effondrer efforce efforcent " +
                "efforcer effrite emballe embarqua embarque embarquent embarquer embellit embrase embrasse embrassent " +
                "embrasser empara emparant empare emparent emparer emparèrent emplit emploie emploient employa " +
                "employer emporta emportait emporte emporter empressa empresse empressent empêcher en enchainent " +
                "enchainer enchaîne enchaînent enchaîner enclenche endorment endormir endormit endort enferme " +
                "enferment enfermer enflamme enflammer enfle enfonce enfoncent enfoncer enfonçait enfouir enfuient " +
                "enfuir enfuit engage engagea engageaient engageait engagent engager engagera engouffre engouffrer " +
                "enivre enlise ennuie ennuient ennuyer enracine enregistre enregistrer enrichir enrichissent enrichit " +
                "enroule enrouler enrôler ensuit ensuivent ensuivit entassent entend entendaient entendait entendent " +
                "entendit entendre enthousiasme entoure entourent entourer entraider entraine entrainent entrainer " +
                "entraînait entraînant entraîne entraînent entraîner entre entremêlent entretenir entretient entretuer " +
                "entête envenime envole envolent envoler essaie essaya essaye essayer essouffle est estimant estime " +
                "estiment estompe estompent estomper excluent excuse excuser exerce exercent exercer exerça exerçait " +
                "exile exiler expatrier expliqua expliquait explique expliquent expliquer expliquerait exporte " +
                "exportent expose exposent exposer exprima exprimait exprimant exprime expriment exprimer exprimera " +
                "extraire extrait exécuta exécute exécutent exécuter habillait habille habillent habiller habitue " +
                "habituer hybride hydrolyse identifie identifient identifier il illustre illustrent illustrer ils " +
                "imaginait imagine imaginer immisce immiscer immobilise impatiente implante implanter implique " +
                "impliquent impliquer imposa imposait imposant impose imposent imposer imposera improvise imprègne " +
                "incarne incarner inclinant incline inclinent incliner incruste incruster indigne indignent infecte " +
                "infecter infiltre infiltrer infliger influencent informer initie initier inquiète inquiètent " +
                "inquiétaient inquiétait inquiéter inscrire inscrit inscrivait inscrivant inscrivent inspira inspirait " +
                "inspirant inspire inspirent inspirer inspirera installa installant installe installent installer " +
                "installera installèrent instaure instruire insère insèrent insérer intensifie intensifient " +
                "intensifier interdit interpose interposer interprète interroge interrogent interroger interrompant " +
                "interrompit interrompre interrompt intitule introduire introduit intègre intègrent intégrant intégrer " +
                "intéressa intéressaient intéressait intéressant intéresse intéressent intéresser intéressera invente " +
                "inverse investir investissent investit invite invitent isole isolent isoler observe observent " +
                "observer obstine obtient occupa occupaient occupait occupant occupe occupent occuper occupera octroie " +
                "offrait offre offrent offrir offrit opposa opposaient opposait opposant oppose opposent opposer " +
                "opposera opposèrent opère opèrent opéra opérait opérer ordonne organisa organisaient organisait " +
                "organise organisent organiser oriente orientent orienter orne ornent ouvraient ouvrait ouvrant ouvre " +
                "ouvrent ouvrir ouvrira ouvrirent ouvrit oxyde unir unissent unit usent user utilise utilisent " +
                "utiliser y ébauche écartant écarte écartent écarter échange échangeaient échangent échanger échappa " +
                "échappaient échappait échappant échappe échappent échapper échauffe échauffent échelonnent échoue " +
                "échouent échouer éclaircit éclaire éclipse éclipser écoule écoulent écouler écrasa écrase écraser " +
                "écria écrie écrire écrit écrivent écroule écroulent écrouler égare éjecter élabore élance élancent " +
                "élancer élargir élargissent élargit éleva élevaient élevait élevant élever éloigna éloignait " +
                "éloignant éloigne éloignent éloigner éloignera élève élèvent élèvera élèverait émanciper émeut " +
                "émouvoir énerve énonce épaissir épaissit épanouir épanouissent épanouit éprend épuise épuisent " +
                "épuiser équilibre équilibrer équiper érige établir établirent établissait établissant établissent " +
                "établit étage étaient était étalant étale étalent étaler étant éteignent éteignit éteindra éteindre " +
                "éteint étend étendaient étendait étendant étendent étendit étendra étendre éternise étirant étire " +
                "étirer étoffe étonnait étonne étonnent étonner étouffe évade évader évanouir évanouit évapore " +
                "évaporer éveille éveiller être",
            ),
            Triple(
                "c", -37,
                "est eût étaient était",
            ),
            Triple(
                "n", -49,
                "a abandonne abandonnera aboutira aboutissent aboutit abrite accepta acceptait acceptant accepte " +
                "acceptent acceptera accepterait accompagne accorde accueille accède acheva achète achève admet " +
                "admettait administre affecte affectent affiche agissent ai aide aie aient aille aimait aime aiment " +
                "ait ajoute alla allaient allait allez allons altère améliorent aperçois apparaissait apparaissent " +
                "apparait apparaît appartenant appartiennent appartient apparut apporta apporte apportent apprend " +
                "appréciait appréciant apprécie apprécient arrange arriva arrivait arrivant arrive arrivent arrivera " +
                "arriverait arriveront arrose arrête arrêtent as assiste assure assurent attaquait attaque attaquent " +
                "atteignait atteignant atteigne atteignent atteignirent atteignit atteindra atteint attend attendait " +
                "attendent attendrai atteste attire attirent attribue aura aurai auraient aurais aurait auras aurez " +
                "auriez aurions aurons auront autorise avaient avais avait avance avançait avez avions avoir avons " +
                "ayant ayez effectue effectuent emploie emploient empêcha empêchait empêche empêchent empêchera en " +
                "encaisse encourage engage engendre enregistre enregistrent entame entend entendait entendez entendit " +
                "entends entra entrait entraîne entre entrent entreprend entrera entretient envisage envisageait " +
                "envoie es espère essaie est eurent eussent eut excluent exclut excède exerce exercera exerça exige " +
                "exigent existaient existait existant existe existent existerait explique exploite explose exprime eût " +
                "habite hésita hésitant hésite hésitent hésitera hésitez ignore imagine implique impliquent importe " +
                "impose incarne incluait incluent inclut indiquait indique indiquent influe inscrit insista insiste " +
                "interdit interprète interrompit interviendra interviennent intervient intègre intéresse ira irai " +
                "irait irons iront observe obtenant obtiendra obtiennent obtient obtint obéit occupait occupe occupent " +
                "offraient offrait offre offrent offrit ont oppose organise osa osaient osais osait osant ose osent " +
                "oserait oublie oubliera oublierai oubliez ouvre ouvrent ouvrit utilisait utilisant utilise utilisent " +
                "utiliser y échappa échappe écoutait écoutant écoute écrit émerge émet émettent épargne épouse " +
                "éprouvait établit étaient étais était étant étiez étions évite évoluant évolue évoluent évoluera " +
                "évoque êtes être",
            ),
            Triple(
                "qu", -64,
                "accroître acteur actrice actuellement adam agent aggraver agricole ai ailier ailleurs ait alexandre " +
                "alice allait allez allons amateur ambassadeur analyste andré angel animateur anna apparaissent " +
                "apparaît apparurent apporte après arbitre architecte arrive arrière artiste as assistant assistante " +
                "attaquant attendez attendu au aucun aucune auguste auparavant auprès aura aurait auteur autrefois aux " +
                "avaient avait avant avec avez avocat avons avril ayant ayrton elle elles empirer emplit en enfant " +
                "enseignant entend entendez entité entraineur entraîneur environ es espéré esse est esther eut eux " +
                "exceptionnellement expert extrêmement henri hier historien historique homer homme hôte ici il " +
                "illustrateur ils importait importe indépendant ingénieur instructeur instrument international " +
                "internet interprète intervient invité isaac occasionnellement occupe officier offrait offre omer on " +
                "onze organisateur organisation orion ultérieurement un une unité utilisent y à éclate écrivain " +
                "éditeur élément émerge éphémère étant étrangers étudiant évêque êtes",
            ),
            Triple(
                "jusqu", -64,
                "alors au aux ici où à",
            ),
            Triple(
                "j", -57,
                "accepte achète achèterai admets admire adorais adore ai aie aille aimais aime aimerais ajoute " +
                "ajouterai allai allais aperçois appartiens appelle apprends appris apprécie arrive arrête attendais " +
                "attendrai attends aurai aurais avais avance avoue en entendais entendis entends erre espère espérais " +
                "essaie essaierai essayais estime eus eusse habite ignorais ignore imagine insiste invite irai irais " +
                "ose oubliais oublie ouvre y écoutais écoute écris éprouve étais étouffe",
            ),
            Triple(
                "m", -62,
                "a adresser agace aide aider aimait aime aimes aimez ait amuse annonce appeler appelez appelle apporte " +
                "apporter apprendre arrive arriver arrête arrêter as asseoir attend attendais attendait attendre " +
                "attends aurait avait avez aviez avoir embrasser emporte empêche empêcher endormir engager ennuie " +
                "ennuies ennuyez entend entendre entends entraîner envoie explique expliquer eût habiller humilier " +
                "importe inquiète interroge intrigue intéresse obéir occupe occuper offre ont écoute écouter étais " +
                "étonne",
            ),
            Triple(
                "lorsqu", -73,
                "elle elles il ils on éclate",
            ),
            Triple(
                "t", -59,
                "accompagne adore ai aider aime appelle appelles apprendre arrive as assure attend attends aurais " +
                "avais embrasse emporte empêche enlever entends envoie es expliquer imagines inquiète écoute écrire " +
                "écris étais",
            ),
            Triple(
                "quelqu", -84,
                "un",
            ),
            Triple(
                "presqu", -57,
                "exclusivement île îles",
            ),
        ),
        "it" to listOf(
            Triple("l", -20, null),
            Triple("dell", -36, null),
            Triple(
                "all", -38,
                "accademia accaduto accensione aeromobile alba alcolismo all allungamento altezza altopiano altro " +
                "ambiente amburgo américa anca anime anno aperto apparecchio aria arrampicata arrivo arte ascensore " +
                "attività atto attribuzione australian autista autodromo avvocatura empire epoca esposizione esterno " +
                "estero età habitat hockey holy immediata improvviso ingresso inizio inquisizione insegnamento " +
                "inseparabile intaglio interno istituto opera ordine orlo ortodossia ospedale ultima ultimo università " +
                "uscita uso utilizzo",
            ),
            Triple(
                "d", -24,
                "accordo acqua acquario affresco altronde ambientazione america amore annunzio aosta appello aragona " +
                "argento aria armata arrampicata arte artificio artiglieria asburgo asina aspe assia astuzia attesa " +
                "austria autore aver azione este europa indipendenza ingresso italia onore or orchestra origine oro " +
                "ossigeno uso",
            ),
            Triple(
                "un", -32,
                "affermata alleata altra ampia anima antica area aristocratica armonica associazione attività " +
                "autostrada azienda azione elezione ereditiera esperienza idea importante intensa intervista opera ora " +
                "orchidea organizzazione orgia ottima ovazione ulteriore unghia unica",
            ),
            Triple(
                "nell", -47,
                "abisso accoppiamento acqua affondamento agosto alba alcol all ambiente ambito anime anno apertura " +
                "aprile arco area argentina aria arizona arlington armadio astrologia attico australia autunno " +
                "azerbaigian eccidio ecuador egyptian emilia eneide esercito estate etiopia ex habitat hip hockey " +
                "horror iliade immaginaria indian indo induismo intelligence interfaccia itinerario occhio opera " +
                "ordine orgoglio origine ospedale osvaldo ottobre ottocento udire ultima ultimo undicesimo",
            ),
            Triple(
                "quest", -22,
                "annata opera organizzazione ultima ultimo",
            ),
            Triple(
                "dall", -51,
                "acqua acquedotto adiacente adidas aggressione agonismo alaska alfa alterazione alto altra altro " +
                "ambrosiana américa anime annegamento architetto arcipelago art associazione astra atleta atletica " +
                "attrazione autopsia ebraismo edison elicottero eroina estonia ex imam ing inizio interprete ipotesi " +
                "iran offerta oracolo orecchio united universal università",
            ),
            Triple(
                "c", -61,
                "entra era erano è",
            ),
            Triple(
                "sull", -31,
                "abbigliamento acqua alfabeto arcipelago aventino elettricità enciclopedia esperanto improvvisazione " +
                "isola itunes olimpo organismo",
            ),
            Triple(
                "anch", -31,
                "egli essa esso io",
            ),
            Triple(
                "quell", -41,
                "anno epoca",
            ),
            Triple(
                "sant", -26,
                "agostino albano andrea angelo anna antonio elisabetta",
            ),
            Triple(
                "s", -28,
                "incontrarono",
            ),
            Triple(
                "tutt", -52,
                "oggi ora",
            ),
        ),
        "ca" to listOf(
            Triple("d", -36, null),
            Triple("l", -21, null),
            Triple(
                "s", -29,
                "abaixa abandonà aboca abracen abraça absorbeix acaba acabaria acabarà acabava acabaven acaben acabi " +
                "acabin acabà acabés accedeix accelera accentua accentuen accepta acceptaran acceptarà accepten " +
                "accepti acciona aclareix acomiada acomiaden acompanya acompanyava acompanyen aconsegueix " +
                "aconsegueixen aconseguia aconseguiria aconseguí aconsella acordà acosta acostava acosten acosti " +
                "acostuma acostumen acredita activa activen actua actualitza acull acumula acumulen acusa adapta " +
                "adapten adhereix adhereixen adjunta admet admeten administra adona adonaren adonen adoni adopta " +
                "adopten adorm adquireix adrecen adreça adverteix afavoreix afegeix afegeixen afegia afegiran afegí " +
                "aferra aferren afilià afina afirma agafa agafen agaró agenolla agita agreuja agrupa agrupen aguanta " +
                "aixeca aixecarà aixecava aixecà aixequen ajorna ajuda ajuden ajunta ajunten ajusta ajusten ajusti " +
                "alcen alegra alimenta alimentava alimenten alinea allarga allargarà allarguen allibera alliberen " +
                "allotja allunya allunyen altera alternen alça amaga amagava amagaven amaguen amplia amplien analitza " +
                "analitzen anaren anava anaven anima anomena anomenaria anomenarà anomenava anomenaven anomenen " +
                "anomenà anticipa anul·la anuncia anunciarà anunciava anuncien anà apaga apaguen aparta apassiona " +
                "apleguen aplica aplicarà aplicava aplicaven apliquen apliqui apodera aprecia apreciava aprecien " +
                "aprenen aprofita aprofitava aprofiten apropa apropava apropaven apropen aprova aprovarà aprovi aprovà " +
                "aproxima aproximen aprèn apunta arregla arriba arribà arrisca arronsa arrossega articula assabenta " +
                "asseca assegura assegurava assembla assemblava assemblen assenta assenyala assenyalen assequen asseu " +
                "assigna assignen assimila associa associen assoleix assumeix assumeixen atansa atendran atorga " +
                "atorgava atorguen atorgà atreveix atreveixen atribueix atribueixen atura aturarà aturen aturi aturà " +
                "aturés augmenta autoritza avalua avaluen avança aventura avorreix edita educa efectua efectuarà " +
                "efectuen elabora elaboren elegeixen eleva eleven elimina eliminen embarca embolica emboliquen emet " +
                "emeten emetrà emmagatzema emmagatzemen emmarca emmarquen emociona empassa empeny emplaça emporta " +
                "emporten emportà empra emprava empraven empren emprenya enamora enamoren encalla encanta encarrega " +
                "encarregarà encarregava encarreguen encarregui encarregà encendrà encenen encomana encén endevina " +
                "endinsa enduen endugué endureix endú enfada enfila enfilen enfoca enfonsa enfonsà enfronta " +
                "enfrontaren enfrontarà enfrontava enfrontaven enfronten enganxa enganxen enganya engega engloba " +
                "enlaira enllaça enorgulleix enriqueix ensenya ensenyava ensenyen ensorra entendrà entenen entenia " +
                "enterra entra entrava entrega entreguen entrena entén envia enviarà enviava envien envolta equivoca " +
                "equivoquen equivoqui erigeix esborra escalfa escalfen escampa escampen escapa escapava escapen escapi " +
                "escau escola escolta escolten escriu escriuen escrivia escrivien escull escullen escurça esdevé " +
                "esforcen esforça esgota esmenta esmenten espanta espanten espatlla especifica especifiquen especula " +
                "espera esperava esperaven esperen estabilitza estableix estableixen establia establien establiren " +
                "establirà establí estan estarà estava estaven estendrà estenen estengué estenia estenien estigui " +
                "estima estimava estimen estira estrena estrenarà estreny estrenà estructura estudia estudien està " +
                "estén esvaeix evapora evidencia evita eviten examina excedeix exclama exclou exclouen excusa executa " +
                "executarà executen exerceix exerceixen exercia exhibeix exhibeixen exigeix exigia exilià expandeix " +
                "explica expliquen exploren explota exploten exporta exportava exporten exposa exposen expressa " +
                "expressen extreu extreuen ha hagi hagin hagueren haguessin hagué hagués haja han hauran hauria " +
                "haurien haurà havia havien hereta hi ho identifica identificava identifiquen ignora ignoren il·lumina " +
                "il·luminen il·lustra imagina imaginava imparteix imparteixen implanta implementa implica importen " +
                "imposa imposava imposen imprimeix inaugurà incendia inclina inclou inclouen incloïa incloïen " +
                "incorpora incorporen incorporà incrementa incrementen indica indicava indigna indiquen indiqui infla " +
                "informa inicia iniciarà iniciava inicien inicià injecta inscriu inscriuen insereix insinua inspira " +
                "inspirava inspiren instal·la instal·larà instal·len instal·là integra integren integrà intensifica " +
                "intensifiquen intenta intentarà intentava intercanvien interessa interessava interessen interpreta " +
                "interpretava interpreten interromp introdueix introdueixen introduí inunden inverteix inverteixen " +
                "investiga investiguen invoca involucra involucren oblida obliden obre obren obri obria obrien obrin " +
                "obriran obrirà obrí obrís observa observen obtenen obtenia obtenien obtindrà obté oculta ocupa " +
                "ocuparà ocupava ocupen ocupà ofega ofereix ofereixen oferia oferien omple omplen ompli omplia omplirà " +
                "oposa oposava oposaven oposen ordena ordenen ordenà organitza organitzava organitzaven organitzen " +
                "organitzà orienta origina originen ubica ubiquen uneix uneixen uneixi uneixin unia uniren unissin " +
                "unís usa usava usaven usen utilitza utilitzaran utilitzaren utilitzarà utilitzava utilitzaven " +
                "utilitzen utilitzi utilitzin utilitzà utilitzés",
            ),
            Triple(
                "n", -62,
                "acaba adona adonen adoni afegeixen alegro alsina anava anà anés aprofita aprofiten arriben augmenta " +
                "emporta enamora encarrega ensenya era eren escapa esdevingué esmenta esperis estava estaven estem " +
                "estic està estàs ets eulàlia exclouen exerceix existeix existeixen explica extreu ha hagi hagués han " +
                "has hauria haurien haurà havia havien he hem heu hi hug ix obté ocupa ofereix oferim oliva oriol " +
                "utilitzen és",
            ),
            Triple(
                "m", -62,
                "acaba acut adono agafa agrada agradaria agradava agradaven agraden agrades ajuda ajudes alegra alegro " +
                "anava aniria arriba atreveixo atreviria encanta encantaria encanten enganyes ensenya entens entén " +
                "equivoco escolta esperava espero estarà estic estima estimava estimes estimo estranya estàs explico " +
                "ha hagi hagués han has hauria haurien hauràs havia havien he heu hi ho imaginava imagino importa " +
                "interessa interessaria interessen omple",
            ),
            Triple(
                "t", -67,
                "adones agrada agradaria agradarà agraden agradi ajuda ajudarà ajudi arribarà asseguro atenen " +
                "atreveixes empeny enfadis ensenyem entenc envia estimes estimo hagi hagis han has hauria hauries " +
                "havies he hem hi ho imagines importa interessa oblidis ofereix",
            ),
        ),
    )

    /**
     * "language/head" (or "language" for all its heads before a noun that have none of their own) -> the frequent words with a
     * vowel or an h first that come after it in almost none of their uses.
     */
    val NEVER: Map<String, String> = mapOf(
        "fr/l" to
            "abandonné abandonnée abord abrite absolument accessible accessibles accompagné accompagnée accueilli " +
            "accède accéder acides actes acteurs actifs actions activement activités actuellement actuels adapté " +
            "adaptée adjoints administrative administrativement admis adultes adversaires affaires affecté affrontent " +
            "afin agents agir agissait agit agricole agricoles agriculteurs ah ailes ailleurs ainsi aires alain albums " +
            "alexandre alfred alger alimenté allemandes allemands alliés allons alors alpes alphabétique amateurs " +
            "amiens amis aménagé aménagés américaines américains anciennes anciens and andré angeles angers animaux " +
            "anna anne annoncé annuelle années ans antilles antoine antonio août apparaissent apparait apparaît " +
            "appareils apparitions appartenait appartenant appartiennent appartient appelée appelées appelés " +
            "applications appliquée appris approximativement apprécié arabes arbres architectes architectural archives " +
            "archéologique archéologiques armes armé armées arrive arrivent arriver arrêtée arrêtés arthur articles " +
            "artisans artistes artistique artistiques arts aspects assez assis associations associée associés assurer " +
            "assurée ateliers athlètes attaques attribué au aucun aucune augmente auparavant auprès auquel aussi " +
            "aussitôt autant auteurs automates automatiquement autonome autorisé autorités autour autrefois autrement " +
            "autres aux avec aventures avril avère aérienne eaux effectue effectué effets efficace efforts eh el elle " +
            "elles employés emprisonné en encore end endroits endémique endémiques enfants enfin enfuir enfuit engagé " +
            "ennemis enregistrements enregistré enseigné ensembles ensuit ensuite entendu enterré enterrée entièrement " +
            "entouré entourée entra entreprend entreprises entrer environ environs eric esclaves espaces espagnols " +
            "espoirs esprits espèces essais essentiellement et etc eu eugène eurent européennes européens euros eux " +
            "exactement exclusivement exemplaires exemples exhaustive existait existe existent exploité expositions " +
            "expulsée expériences extrêmement exécuté habitants habitations habituellement habité hall halte hameau " +
            "harry hasard haut haute hautes hauteur hauts hectares henri henry heures heureusement histoires " +
            "historiens historiquement historiques hiérarchie hockey hommes hongrie hors house huit huitième humaines " +
            "humains humide humides hypothèses hélène héros hôtels hôtes ici identiques idées il illustrations ils " +
            "images immeubles immédiatement impliqué importantes importants importe incertaine inclus indiens indiqué " +
            "indiquée indiqués individus industries indépendants influencé informations inhumé initial initialement " +
            "inscriptions inscrite inscrits insectes inspiré installations installé installée installés institutions " +
            "instruments interdite internationales internationaux intervenir intervient intégrée intérêts invités " +
            "inédite issu issues issus italiens objectifs objets obligatoire observations obtenu occupé occupée " +
            "octobre océanique of officielle officiellement officielles officiers oh oiseaux olympiques onze " +
            "opérations ordonné ordres oreilles organisations organise organismes organisé organisée organisées " +
            "organisés orientales orientée originaire originaires origines orléans orné orthodoxe ou oui outils ouvert " +
            "ouverte ouvertes ouverts ouvrages ouvriers où uni uniquement unis unités universitaires universités uns " +
            "urbaine usines utilisateurs utilisé utilisée utilisées utilisés yeux york à échanges échappe échecs " +
            "échoue éclate écoles économique économiques écria écrite écrites écrits écrivains édifices éditions édité " +
            "édouard également églises élections électrique électriques élevé élevée élevés éliminatoires éliminé " +
            "éliminée élus élèves éléments émile émissions épisodes épreuves équipements équipes équipé équipés érigé " +
            "établie établissements étages étaient était étapes états étend étienne étoiles étrangers étrangères " +
            "études étudiants étudié étés éventuellement évidemment évoluait évolue évoluer évolué évènements " +
            "événements évêques êtres îles œufs œuvres",
        "fr/d" to
            "a abandonne abandonné abandonnée abrite accepte accessible accessibles accompagne accompagné accompagnée " +
            "accueille accueilli accède achève acquiert actif activement actuel actuelle actuellement adapté adaptée " +
            "adjoints administratif administrative administrativement adopte adopté affecté affirme affrontent afin " +
            "africaine agissait agit agricole agricoles ah ai aimait aime ainsi aisne ait ajouta ajoute alimentaire " +
            "alimenté allait allant allemande allez allons allée alpes alphabétique amie amoureuse amène aménagé " +
            "aménagés américain américaine américaines and angeles anglaise annoncé annuel annuelle ans antilles " +
            "apparaissent apparait apparaît apparente appartenait appartenant appartiennent appartient appelait " +
            "appelle appelé appelée appelées applique appliquée apporte apprend appris apprécié appuie archipel " +
            "architectural archéologique archéologiques armé arrive arrivent arrivé arrête arrêté arrêtée artistique " +
            "assassiné assiste associée assure assurée atlantique atteint attend attire attribue attribué au augmente " +
            "auparavant auprès auquel auraient aurait auront aussi aussitôt automatiquement autorisé autour autrement " +
            "aux avaient avais avait avec avez avons avère ayant aérienne aîné effectue effectué eh emploie emporte " +
            "emprisonné empêche encore end endémique endémiques enfin enfuir enfuit engage engagé enregistre " +
            "enregistré enseigné ensuit ensuite entend entendu enterré enterrée entière entièrement entouré entourée " +
            "entra entraîne entreprend envers environs envoie envoyé espagnole essaie essentiel essentiellement est et " +
            "etc eurent européen européenne européennes eurovision eut exactement exclusivement exerce exhaustive " +
            "existait existe existent explique exploité expose exprime expulsée extrêmement exécutif exécuté eût " +
            "habite habituellement habité hall halte hameau hasard haut haute hautes hauteur hauts hebdomadaire " +
            "heureusement heureux historique historiquement historiques hiérarchie hockey hongrie hors house huit " +
            "huitième humaine humaines humide humides héros identique identiques ignore il illustre ils immédiatement " +
            "implique impliqué importante importe impose impérial impériale incertaine inclus inclut inconnue indique " +
            "indiquent indiqué indiquée indiqués individuel industrielle indépendant indépendante influencé inférieur " +
            "inférieure inhumé initial initiale initialement inscrit inscrite inspire inspiré installe installent " +
            "installé installée installés interdite international internationale internationales interne intervient " +
            "introduit intègre intégralité intégré intégrée intéresse intéressé intérieure inverse inédite irlandaise " +
            "issu issus italienne observe obtenu obtient obtint occidental occidentale occupe occupent occupé occupée " +
            "océanique of offensif officielle officiellement officielles oh olympique olympiques on ont onze oppose " +
            "opposé ordonné organise organisé organisée organisées organisés orientale orientales orienté orientée " +
            "originaire originale orné orthodoxe ou oui ouvert ouverte ouvertes ouvre uni unique uniquement unis uns " +
            "urbaine utilisant utilise utilisent utilisé utilisée utilisées utilisés à échappe échoue éclate " +
            "économique économiques écria écrit écrite édité également électrique électriques élevait élevé élevée " +
            "élevés éliminé éliminée éponyme équipé équipée équipés érigé établi établie établit étaient était étant " +
            "étrangère étrangères étroite étudia étudie étudié évidemment évoluait évolue évolué évoque êtes",
        "it" to
            "a abbandonata abbandonò abbastanza abile abitudini accanto accede accetta accettò accolto acque ad " +
            "addirittura adesso adulti aerei affidata affreschi aggiuntive agli ai aiutare alberi alberto alcun alcuna " +
            "alcune alcuni alessandro alex ali alla alle alleati allievi allo allungato almeno altari alti altre " +
            "altresì altri ama ambientato ambienti american amici amministrativo anche ancora and andata anderson andò " +
            "angeles animali anna anni annualmente anteriori antiche antichi antonio appaiono appare appartenenti " +
            "appartengono appartiene apparve appassionato appena applicazioni apre archivi aree armi arrangiamenti " +
            "arrestato arriva arrivano arrivò arti articoli artisti artistico assegnato assente assieme assunse " +
            "assunto atleti atti attiva attori attorno attraversa attraverso attribuito attualmente autori avendo " +
            "avere avrebbe avuto avvenne avviene award aziende e ebbe ebbero ebrei eccetto economico ed edifici " +
            "edizioni effetti egli elementi elencati eletto elettrica elezioni ella entra entrambe entrambi entrate " +
            "entro entrò episcopale episodi era erano eric esce esclusivamente esempi esempio esemplari esiste " +
            "esistono essa esse essendo essenzialmente essere essi esso est estende esterni estremamente europea " +
            "europee europei eventi hall hanno i idee il immagini immediatamente impianti importanti in inc incarichi " +
            "incinta include includono incluso incontra incontrano incontri indagini indica indicati indicato " +
            "indipendenti industriale inedita infatti inferiori infine influenzato informazioni inglesi inizi inizia " +
            "inizialmente iniziano iniziarono iniziato iniziò innamora inoltre insediamenti insegnò inserito intanto " +
            "interamente interessi interna internazionali interne interni interpreta interpretato interpreti " +
            "intitolata intitolato intraprese introdotto invece invertebrati io is isole ispirato istituzioni italiana " +
            "italiane italiani o occasionalmente occasioni occhi occidentale occupa occupato occupò of off offre " +
            "oggetti oggi ogni ognuno olimpiadi olimpiche olimpici oltre one operazioni opere oppure ordini ore " +
            "orecchie organizza organizzata organizzati organizzato originali originariamente origini ormai ospita " +
            "ospiti ottenendo ottenere ottenne ottenuto ottiene otto out ove ovest ovvero ovviamente uccelli uccide " +
            "uccidere uccisi ucciso ufficiale ufficiali ufficialmente ulteriori ulteriormente ultime ultimi umana " +
            "umani un una uniti unito uomini up usa usata usate usati usato uscito uscì utilizza utilizzando " +
            "utilizzata utilizzate utilizzati utilizzato york you young è",
        "ca/l" to
            "a abandonar abans acabar accedeix accedir acceptar accions aconseguir aconseguit actes activitats actua " +
            "actuacions actualment actuals actuar ací addicionals adoptar adults afegeix afegir agafar agents agrada " +
            "agradaria agrícoles ahir aigües aixecar així això ajudar al alemanys ales algun alguna algunes alguns " +
            "algú alhora aliments allà allí almenys als altes altres alts alumnes amb ambdues ambdós americans amics " +
            "ampliar amunt anar anat and animals aniran anirà aniré anomenar anteriors antics antigament antigues anys " +
            "apareix apareixen aparèixer aplicacions aplicar aprendre aproximadament apunta aquell aquella aquelles " +
            "aquells aquest aquesta aquestes aquests aquí arbres arcs armes arrels arriba arribar arribat arriben " +
            "articles artistes arts aspectes assegut assistir assolir atacar atacs aturar augmenta aus autoritats " +
            "autors avall avançar aviat avions aïllat e econòmiques edicions edificis efectes eines el ela eleccions " +
            "electoral elements eliminar ell ella elles ells els em ema empreses en ena encara endavant endèmica " +
            "enguany enllà enrere ensenyar entendre enterrat entitats entra entrades entre enviar envoltada envoltat " +
            "episodis equips eren erra es escales escapar escenes esclaus escolar escoles escoltar escriptors escrites " +
            "escrits escriure esdeveniments esforços esglésies espais espanyols especialment especials espectacles " +
            "esperar esports espècies essa essent establir estacions estar estats estava estaven estendre estils " +
            "estrangers estrelles estructures estudiants estudiar estudis estudià està estén et etapes ets europeus " +
            "euros evitar exactament excepte exclusivament exemplars exemples exercir existeix existeixen explicar " +
            "exposicions exteriors extremadament extrems habitants habitatges habitualment habituals hac hagut hall " +
            "haver high hill història històrica històricament històrics històries ho hom homes hores humana humans " +
            "humits hàbitats i idees identificar identitat idiomes igualment illes imatge imatges immediatament " +
            "immigrants importants importància incloent inclou incloure inclòs incorporar independents independència " +
            "indica individuals individus indonèsia indústria indústries infants inferiors influència informació " +
            "ingressos inicial inicialment iniciar inscripció insectes instal·lacions instal·lar institucions " +
            "institució instruments intenció intentar interessos interiors internacional internacionals interpretació " +
            "interpretar intervenció introduir invertebrats investigació irlanda irregular irregulars italiana itàlia " +
            "o oberta obertes obertures objectes objectius obres obrir observar obstant obtenir ocasionalment ocasions " +
            "ocells ocupar ocupat of oferir oficials oficines olímpics on operacions ordres orelles organismes " +
            "organitzacions organitzar orientada originalment originals originari orígens ous ulleres ulls un una unes " +
            "unir unit unitats units universitat universitats unió uns us usar usos usuaris utilitzada utilitzant " +
            "utilitzar utilitzat utilitzats york àlbums àmpliament àrees èxits és últims únicament útil",
        "ca/d" to
            "a acaba acaben accedeix aconsegueix aconseguit aconseguí acostuma activa actua actual actualment acull " +
            "addicionals administrativa afecta afegeix afegit agafa agenda agrada agradaria agrícola agrícoles aixeca " +
            "així al alhora alimenta alimenten als amb americana americà anat anava anaven and anem anglesa aniran " +
            "anirà aniré anomena anomenat anomenen anteriorment antiga antigament anual apaga apareix apareixen aplica " +
            "apunta arquitectònic arriba arribat arriben artístic artística atlàntic augmenta aviat aïllat e econòmic " +
            "econòmica el ela electoral electrònic elegit els em ema ena encara endavant endemà endèmica enllà enrere " +
            "ens enterrat entra envoltada envoltat era eren erra es escolar escollit escrit escrita escrites escriu " +
            "esmenta esmentat espacial espanyola especialment especials esportiu esportiva essa essent estan estatal " +
            "estava estaven estem estic estudià està estàndard estén et ets eulàlia europea europeu exactament excepte " +
            "exclusivament existeix existeixen explica ha habita habitualment habituals hac hagi hagut hagués hall han " +
            "has hauria haurien haurà havia havien he hem heu hi high hill històricament ho humana humits humà i " +
            "igualment immediatament implica important incloent inclou inclouen incloïa inclòs indica individual " +
            "inicial inicialment intenta interessant internacional iran irregular o obert oberta obre obren observa " +
            "obstant obté ocasionalment occidental ocupa ocupat of ofereix ofereixen olímpics oncle organitza " +
            "orientada oriental original originalment originari unit units us usa utilitza utilitzada utilitzant " +
            "utilitzat utilitzats utilitzen york àmpliament és últims únic única",
    )

    /** language -> heads (and parts of words) in the dictionary that are far more often a head than a word. */
    val ALONE: Map<String, String> = mapOf(
        "fr" to "aujourd jusqu lorsqu puisqu qu quelqu",
        "it" to "all anch dall dell dov nell quell quest sant sull tutt",
        "ca" to "",
    )

    /** language -> words on the same keys as a glued form that is more common in the text ("cest", "lune"). */
    val BEHIND: Map<String, String> = mapOf(
        "fr" to
            "cen cest cetait cétait daccord dailleurs dal damiens damour dane dangers darc darcy dares dart daube " +
            "dautres davoir delire delle den deu dex dh dif dil dinde dio dor dorion dorval dou douche douché dun dune " +
            "dx dy décrire démettre démissions détendre dévaluation dévolution jai jaime javais jen jetais jy labbé " +
            "lai laide laine lainé lair lal lallemand lamas lame laminé lamour lamoureux lan lange langlais larcher " +
            "largent larme lau lautre lavait lavant lavent lavez lavis lavoine lavoir least leau leclair ledit legal " +
            "lego len lescaut lest lestrade lex lhistoire lhomme linde linn liseré lisle lob loiseau lon londe lor " +
            "lorne louie louverture luck lun lune lx ly lâ lé légalité lépine lévêque mas men metre my na nai nas nen " +
            "nes nest nimporte nose ny qua quelle quelles quelquun ques quest quil quils quon sen sest sil sils sy tai " +
            "taï ten ty",
        "it" to
            "ce cera cerano cè daccordo daria dor doro dun duna lal lala laquila lauto lex lho lm lora lá santangelo",
        "ca" to
            "dal dalla dany dara daus debó deix deixe dell della dellà den divan don donés dou dun duna dunes dus " +
            "dónes lada lali laliga lana lau lego len lens lex loca lona lou lu luna mès nes save sel sha shi sobren " +
            "than",
    )
}
