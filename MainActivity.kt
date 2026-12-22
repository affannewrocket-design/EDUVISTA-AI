package com.eduvista.max

import android.os.Bundle
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import androidx.work.*
import com.eduvista.max.data.*
import com.eduvista.max.learning.StudyEngine
import com.eduvista.max.learning.StudyQuestion
import com.eduvista.max.learning.ExamItem
import com.eduvista.max.worker.PdfExtractionWorker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.ceil

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent { EduVistaTheme { EduVistaRoot() } } }
}
private val Navy=Color(0xFF0B1224); private val Panel=Color(0xFF15233D); private val Blue=Color(0xFF7697FF); private val Mint=Color(0xFF55D6B2); private val Soft=Color(0xFFB8C6E4)
@Composable private fun EduVistaTheme(content:@Composable ()->Unit) { MaterialTheme(colorScheme=darkColorScheme(primary=Blue,secondary=Mint,background=Navy,surface=Panel),content=content) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun EduVistaRoot() {
    val context= LocalContext.current
    val dao= remember { EduDatabase.get(context).dao() }
    val repo= remember { BookRepository(context,dao) }
    val books by repo.books.collectAsState(initial=emptyList())
    val activeId by repo.activeBookId.collectAsState(initial=null)
    val active=books.firstOrNull { it.id==activeId }
    val nav= rememberNavController(); val scope= rememberCoroutineScope()
    var importError by remember { mutableStateOf<String?>(null) }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            var last:String?=null; var failed=0
            uris.forEach { uri -> repo.importPdf(uri).fold(onSuccess={result->
                val id=result.bookId
                last=id
                if (result.duplicate) {
                    importError="Duplicate PDF detected. '${books.firstOrNull { it.id == id }?.title ?: "This book"}' is already in My Library; the existing copy was kept."
                } else {
                    val request=OneTimeWorkRequestBuilder<PdfExtractionWorker>().setInputData(workDataOf("bookId" to id)).addTag("pdf-$id").build()
                    WorkManager.getInstance(context).enqueueUniqueWork("extract-$id",ExistingWorkPolicy.KEEP,request)
                }
            },onFailure={failed++;importError=it.message ?: "Could not import PDF"}) }
            if(last!=null) nav.navigate("library") { launchSingleTop=true }
            if(failed>0 && last!=null) importError="$failed file(s) could not be imported. Other selected books were queued."
        }
    }
    Scaffold(containerColor=Navy,topBar={TopAppBar(title={Text("EDUVISTA AI MAX 2.1",fontWeight=FontWeight.Bold)},colors=TopAppBarDefaults.topAppBarColors(containerColor=Navy,titleContentColor=Color.White))},
        bottomBar={NavigationBar(containerColor=Panel){
            val route=nav.currentBackStackEntryAsState().value?.destination?.route
            NavigationBarItem(selected=route=="dashboard",onClick={nav.navigate("dashboard"){launchSingleTop=true}},icon={Icon(Icons.Default.Home,null)},label={Text("Dashboard")})
            NavigationBarItem(selected=route=="library",onClick={nav.navigate("library"){launchSingleTop=true}},icon={Icon(Icons.Default.MenuBook,null)},label={Text("My Library")})
        }}) { pad ->
        NavHost(navController=nav,startDestination="dashboard",modifier=Modifier.padding(pad)) {
            composable("dashboard") { DashboardScreen(active,books.size,dao,onImport={picker.launch(arrayOf("application/pdf"))},onChange={nav.navigate("library")},onContinue={if(active!=null)nav.navigate("book/${active.id}")}) }
            composable("library") { LibraryScreen(books,activeId,importError,onClearError={importError=null},onImport={picker.launch(arrayOf("application/pdf"))},onOpen={b->scope.launch{repo.setActive(b.id);dao.updateBook(b.copy(lastOpenedAt=System.currentTimeMillis()));nav.navigate("dashboard"){popUpTo("dashboard"){inclusive=false};launchSingleTop=true}}},onDelete={b->scope.launch{if(b.id==activeId)repo.setActive(null);repo.deleteBook(b)}},onCancel={id->WorkManager.getInstance(context).cancelUniqueWork("extract-$id")},onRetry={b->val req=OneTimeWorkRequestBuilder<PdfExtractionWorker>().setInputData(workDataOf("bookId" to b.id)).build();WorkManager.getInstance(context).enqueueUniqueWork("extract-${b.id}",ExistingWorkPolicy.REPLACE,req)}) }
            composable("book/{id}",arguments=listOf(navArgument("id"){type=NavType.StringType})) { entry ->
                val id=entry.arguments?.getString("id").orEmpty(); val chapters by dao.observeChapters(id).collectAsState(initial=emptyList()); val book=books.firstOrNull{it.id==id}
                ChapterScreen(book,chapters,dao,onChapter={ch->nav.navigate("learn/$id/${ch.id}")})
            }
            composable("learn/{bookId}/{chapterId}",arguments=listOf(navArgument("bookId"){type=NavType.StringType},navArgument("chapterId"){type=NavType.StringType})) { entry ->
                LearningScreen(entry.arguments?.getString("bookId").orEmpty(),entry.arguments?.getString("chapterId").orEmpty(),dao)
            }
        }
    }
}

@Composable private fun DashboardScreen(book:BookEntity?,bookCount:Int,dao:EduDao,onImport:()->Unit,onChange:()->Unit,onContinue:()->Unit) {
    val chapters by if(book!=null) dao.observeChapters(book.id).collectAsState(initial=emptyList()) else remember { mutableStateOf(emptyList()) }
    val stages by if(book!=null) dao.observeBookStages(book.id).collectAsState(initial=emptyList()) else remember { mutableStateOf(emptyList()) }
    val total=chapters.size*6; val done=stages.count{it.completed}; val progress=if(total==0)0f else done.toFloat()/total
    val animated by animateFloatAsState(progress,label="book progress")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        Text("YOUR PERSONAL LEARNING SPACE",color=Blue,style=MaterialTheme.typography.labelMedium)
        Text("Learn smarter. Remember longer.",style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold)
        if(book==null) Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(22.dp)) { Column(Modifier.padding(22.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){Icon(Icons.Default.AutoStories,null,tint=Blue,modifier=Modifier.size(38.dp));Text("Start with your first textbook",style=MaterialTheme.typography.titleLarge);Text("Import a PDF. EDUVISTA will extract readable text, organize it into chapters and build a study path. Your books stay on this device.",color=Soft);Button(onClick=onImport){Text("Import Book")}} }
        else Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(22.dp)){Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Text("ACTIVE BOOK",color=Mint,style=MaterialTheme.typography.labelMedium);Text(book.title,style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
            Text("${book.pageCount} pages · ${book.extractionStatus}",color=Soft);LinearProgressIndicator(progress={if(book.extractionStatus=="Completed")1f else 0f},modifier=Modifier.fillMaxWidth())
            Text(book.extractionMessage,color=Soft,style=MaterialTheme.typography.bodySmall)
            Text("Learning stages completed: $done / $total",color=Soft);LinearProgressIndicator(progress={animated},modifier=Modifier.fillMaxWidth())
            Button(onClick=onContinue,modifier=Modifier.fillMaxWidth(),enabled=book.extractionStatus=="Completed"&&chapters.isNotEmpty()){Text("Continue Learning")}
            OutlinedButton(onClick=onChange,modifier=Modifier.fillMaxWidth()){Text("Change Book")}
        }}
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){MiniStat("My books",bookCount.toString(),Modifier.weight(1f));MiniStat("Study stages",done.toString(),Modifier.weight(1f));MiniStat("Chapters",chapters.size.toString(),Modifier.weight(1f))}
        Card(colors=CardDefaults.cardColors(containerColor=Panel)){Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){Text("Smart study cycle",fontWeight=FontWeight.Bold);Text("Learn → Understand → Practice → Recall → Exam",color=Soft);Text("Quick Revision compresses key ideas into a short review. Practice checks whether you can actually remember and apply them.",style=MaterialTheme.typography.bodySmall,color=Soft)}}
    }
}
@Composable private fun MiniStat(label:String,value:String,modifier:Modifier=Modifier){Card(modifier=modifier,colors=CardDefaults.cardColors(containerColor=Panel)){Column(Modifier.padding(12.dp)){Text(value,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text(label,color=Soft,style=MaterialTheme.typography.bodySmall)}}}

@Composable private fun LibraryScreen(books:List<BookEntity>,activeId:String?,error:String?,onClearError:()->Unit,onImport:()->Unit,onOpen:(BookEntity)->Unit,onDelete:(BookEntity)->Unit,onCancel:(String)->Unit,onRetry:(BookEntity)->Unit){
    var query by remember{mutableStateOf("")};var sort by remember{mutableStateOf("Recent")};var pending by remember{mutableStateOf<BookEntity?>(null)}
    val filtered=books.filter{it.title.contains(query,true)||it.fileName.contains(query,true)}.let{if(sort=="A–Z")it.sortedBy{b->b.title.lowercase()}else it.sortedByDescending{b->b.importedAt}}
    Column(Modifier.fillMaxSize().padding(16.dp)){
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Text("My Library",style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold);Button(onClick=onImport){Icon(Icons.Default.Add,null);Text("Import")}}
        OutlinedTextField(query,{query=it},modifier=Modifier.fillMaxWidth().padding(vertical=10.dp),placeholder={Text("Search books")},leadingIcon={Icon(Icons.Default.Search,null)})
        Row(verticalAlignment=Alignment.CenterVertically){Text("Sort by",color=Soft);Spacer(Modifier.width(8.dp));FilterChip(selected=sort=="Recent",onClick={sort="Recent"},label={Text("Recent")});Spacer(Modifier.width(8.dp));FilterChip(selected=sort=="A–Z",onClick={sort="A–Z"},label={Text("A–Z")})}
        if(error!=null) Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF422637)),modifier=Modifier.fillMaxWidth()){Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically){Text(error,Modifier.weight(1f),color=Color.White);IconButton(onClick=onClearError){Icon(Icons.Default.Close,null)}}}
        if(filtered.isEmpty()) Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Column(horizontalAlignment=Alignment.CenterHorizontally){Icon(Icons.Default.LibraryBooks,null,tint=Blue,modifier=Modifier.size(48.dp));Text(if(books.isEmpty())"Your library is empty" else "No matching books");if(books.isEmpty())Button(onClick=onImport){Text("Import Book")}}}
        else LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(vertical=12.dp)){items(filtered,key={it.id}){b->
            Card(colors=CardDefaults.cardColors(containerColor=Panel)){Column(Modifier.padding(15.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){Icon(Icons.Default.PictureAsPdf,null,tint=Blue,modifier=Modifier.size(40.dp));Spacer(Modifier.width(12.dp));Column(Modifier.weight(1f)){Text(b.title,fontWeight=FontWeight.Bold);Text(b.fileName,color=Soft,style=MaterialTheme.typography.bodySmall)};if(b.id==activeId)AssistChip(onClick={},label={Text("ACTIVE")})}
                Text("${b.pageCount} pages · ${b.extractionStatus}",color=Mint);if(b.lastOpenedAt>0)Text("Last opened: ${SimpleDateFormat("dd MMM yyyy, HH:mm",Locale.getDefault()).format(Date(b.lastOpenedAt))}",color=Soft,style=MaterialTheme.typography.bodySmall);Text(b.extractionMessage,color=Soft,style=MaterialTheme.typography.bodySmall)
                Row { Button(onClick={onOpen(b)},enabled=b.extractionStatus=="Completed"){Text("Select book")};Spacer(Modifier.width(8.dp));if(b.extractionStatus in listOf("Waiting","Importing","Extracting","Saving"))OutlinedButton(onClick={onCancel(b.id)}){Text("Cancel")};if(b.extractionStatus in listOf("Failed","Cancelled"))OutlinedButton(onClick={onRetry(b)}){Text("Retry")};OutlinedButton(onClick={pending=b}){Text("Delete")} }
            }}
        }}
    }
    pending?.let{b->AlertDialog(onDismissRequest={pending=null},title={Text("Delete book?")},text={Text("The PDF and all progress for '${b.title}' will be deleted from this device. This cannot be undone.")},confirmButton={TextButton(onClick={onDelete(b);pending=null}){Text("Delete")}},dismissButton={TextButton(onClick={pending=null}){Text("Cancel")}})}
}

@Composable private fun ChapterScreen(book:BookEntity?,chapters:List<ChapterEntity>,dao:EduDao,onChapter:(ChapterEntity)->Unit){
    val rows by book?.let{dao.observeBookStages(it.id).collectAsState(initial=emptyList())} ?: remember{mutableStateOf(emptyList())}
    Column(Modifier.fillMaxSize().padding(16.dp)){
        Text(book?.title?:"Book chapters",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold);Text("Choose a chapter to continue. Each chapter keeps its own progress.",color=Soft)
        if(chapters.isEmpty())Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Text(book?.extractionMessage?:"Waiting for extraction…",color=Soft)}
        else LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(vertical=14.dp)){items(chapters,key={it.id}){ch->val completed=rows.count{it.chapterId==ch.id&&it.completed};Card(onClick={onChapter(ch)},colors=CardDefaults.cardColors(containerColor=Panel)){Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){Text(ch.title,fontWeight=FontWeight.Bold);Text("Pages ${ch.startPage}–${ch.endPage} · $completed / 6 stages",color=Soft);LinearProgressIndicator(progress={completed/6f},modifier=Modifier.fillMaxWidth())}}}}
    }
}

private val stages=listOf("VIDEO","NOTES","MCQ","SQ","CQ","EXAM")
@Composable private fun LearningScreen(bookId:String,chapterId:String,dao:EduDao){
    val scope= rememberCoroutineScope(); val context= LocalContext.current
    var chapter by remember(chapterId){mutableStateOf<ChapterEntity?>(null)}
    val saved by dao.observeStages(bookId,chapterId).collectAsState(initial=emptyList())
    val learningProgress by dao.observeLearningProgress(bookId,chapterId).collectAsState(initial=null)
    var stage by remember(chapterId){mutableStateOf("VIDEO")};var scene by remember(chapterId){mutableIntStateOf(0)}
    var writtenAnswers by remember(chapterId){mutableStateOf(mapOf<String, Map<Int, String>>())}
    var mcqAnswer by remember(chapterId){mutableStateOf("")}
    var selected by remember(chapterId){mutableIntStateOf(-1)};var questionIndex by remember(chapterId){mutableIntStateOf(0)}
    var examStarted by remember(chapterId){mutableStateOf(false)};var examFinished by remember(chapterId){mutableStateOf(false)};var seconds by remember(chapterId){mutableIntStateOf(3600)}
    var examAnswers by remember(chapterId){mutableStateOf(mapOf<Int,String>())};var feedback by remember{mutableStateOf<String?>(null)}
    LaunchedEffect(chapterId){chapter=dao.chapter(chapterId)}
    LaunchedEffect(learningProgress?.updatedAt){learningProgress?.currentStage?.takeIf{it in stages}?.let{stage=it}}
    LaunchedEffect(saved,stage){saved.firstOrNull{it.stage==stage}?.payload?.let{payload->if(stage=="VIDEO")scene=payload.toIntOrNull()?:scene}}
    val ch=chapter
    var ttsReady by remember { mutableStateOf(false) }
    val tts = remember { TextToSpeech(context) { status -> ttsReady = status == TextToSpeech.SUCCESS } }
    DisposableEffect(tts) { onDispose { tts.stop(); tts.shutdown() } }
    if(ch==null){Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){CircularProgressIndicator()};return}
    val completed=saved.filter{it.completed}.map{it.stage}.toSet()
    val facts=remember(ch.id,ch.text){StudyEngine.facts(ch)}
    val mcqs=remember(ch.id,ch.text){StudyEngine.questions(ch).take(20)}
    val sqs=remember(ch.id,ch.text){StudyEngine.shortQuestions(ch)}
    val cqs=remember(ch.id,ch.text){StudyEngine.creativeQuestions(ch)}
    val examItems=remember(ch.id,ch.text){StudyEngine.exam(ch)}
    val sceneLines=remember(ch.id,ch.text){facts.take(12)}
    LaunchedEffect(saved,stage){
        if(stage=="EXAM") saved.firstOrNull{it.stage=="EXAM"&&!it.completed}?.payload?.takeIf{it.isNotBlank()}?.let{payload->
            runCatching { examAnswers=parseAnswersJson(payload) }
        }
        if(stage=="SQ" || stage=="CQ") saved.firstOrNull{it.stage==stage}?.payload?.takeIf{it.isNotBlank()}?.let{payload->
            runCatching { writtenAnswers=writtenAnswers + (stage to parseAnswersJson(payload)) }
        }
    }
    LaunchedEffect(examAnswers,stage,examStarted,examFinished){
        if(stage=="EXAM"&&examStarted&&!examFinished){val json=JSONObject();examAnswers.forEach{(k,v)->json.put(k.toString(),v)};dao.saveStage(StageProgressEntity(bookId,chapterId,"EXAM",false,json.toString()))}
    }
    LaunchedEffect(examStarted,examFinished,seconds){
        if(examStarted&&!examFinished){
            if(seconds>0)delay(1000)
            if(seconds>0&&!examFinished)seconds--
            else if(seconds==0&&!examFinished){
                examFinished=true
                val objective=examItems.mapIndexedNotNull{idx,item->if(item.type=="MCQ"&&examAnswers[idx]!=null)if(examAnswers[idx]==item.answerIndex.toString())item.marks else 0 else null}.sum()
                dao.saveExam(ExamAttemptEntity(bookId=bookId,chapterId=chapterId,score=objective.toDouble(),total=20.0,answersJson=answersJson(examAnswers)))
                completeStage(scope,dao,bookId,chapterId,"EXAM",answersJson(examAnswers))
                feedback="Time expired. Exam submitted. Objective score: $objective / 20; written answers need review."
            }
        }
    }
    val currentIndex=stages.indexOf(stage).coerceAtLeast(0)
    Column(Modifier.fillMaxSize().padding(horizontal=14.dp)){
        Text(ch.title,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=12.dp))
        Text("${completed.size} of 6 stages completed",color=Soft,style=MaterialTheme.typography.bodySmall)
        LinearProgressIndicator(progress={completed.size/6f},modifier=Modifier.fillMaxWidth().padding(vertical=8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) { stages.forEachIndexed{i,s->val unlocked=StudyEngine.stageUnlocked(s,completed);FilterChip(selected=stage==s,onClick={if(unlocked){stage=s;scope.launch{dao.saveProgress(LearningProgressEntity(bookId,chapterId,completed.joinToString(","),s))}}else feedback="Complete previous stages to unlock $s."},enabled=unlocked,label={Text(if(s in completed)"✓ $s" else s)})} }
        if(feedback!=null){Text(feedback!!,color=Mint,modifier=Modifier.clickable{feedback=null}.padding(vertical=5.dp))}
        when(stage){
            "VIDEO" -> VideoLesson(ch,sceneLines,scene,{scene=it;scope.launch{dao.saveStage(StageProgressEntity(bookId,chapterId,"VIDEO",false,it.toString()))}},onSpeak={text->if(ttsReady){tts.setLanguage(if(Regex("[\\u0980-\\u09FF]").containsMatchIn(text))Locale("bn","BD") else Locale.US);tts.speak(text,TextToSpeech.QUEUE_FLUSH,null,"eduvista-scene")}else feedback="Text-to-speech is still starting or is unavailable on this device."},onComplete={completeStage(scope,dao,bookId,chapterId,"VIDEO");feedback="Video lesson completed. Notes unlocked."})
            "NOTES" -> NotesStage(ch,facts,onComplete={completeStage(scope,dao,bookId,chapterId,"NOTES");feedback="Notes reviewed. MCQ unlocked."})
            "MCQ" -> PracticeStage("MCQ",mcqs,questionIndex,{questionIndex=it},selected,{selected=it},mcqAnswer,{mcqAnswer=it},onComplete={completeStage(scope,dao,bookId,chapterId,"MCQ");feedback="MCQ practice completed. SQ unlocked."})
            "SQ" -> WrittenStage("Short Questions",sqs,writtenAnswers["SQ"].orEmpty(),onAnswer={index,value->
                val updated=writtenAnswers["SQ"].orEmpty()+(index to value);writtenAnswers=writtenAnswers+("SQ" to updated)
                scope.launch{dao.saveStage(StageProgressEntity(bookId,chapterId,"SQ","SQ" in completed,answersJson(updated)))}
            },onComplete={val payload=writtenAnswers["SQ"].orEmpty();if(payload.values.none{it.isNotBlank()})feedback="Write at least one answer before completing." else {completeStage(scope,dao,bookId,chapterId,"SQ",answersJson(payload));feedback="SQ completed. CQ unlocked."}})
            "CQ" -> WrittenStage("Creative Questions",cqs,writtenAnswers["CQ"].orEmpty(),onAnswer={index,value->
                val updated=writtenAnswers["CQ"].orEmpty()+(index to value);writtenAnswers=writtenAnswers+("CQ" to updated)
                scope.launch{dao.saveStage(StageProgressEntity(bookId,chapterId,"CQ","CQ" in completed,answersJson(updated)))}
            },onComplete={val payload=writtenAnswers["CQ"].orEmpty();if(payload.values.none{it.isNotBlank()})feedback="Write an answer before completing." else {completeStage(scope,dao,bookId,chapterId,"CQ",answersJson(payload));feedback="CQ completed. Exam unlocked."}})
            "EXAM" -> ExamStage(examItems,examStarted,examFinished,seconds,questionIndex,{questionIndex=it},examAnswers,{examAnswers=it},onStart={examStarted=true},onSubmit={
                examFinished=true;val attempted=examAnswers.size
                val objective=examItems.mapIndexedNotNull{idx,item->if(item.type=="MCQ"&&examAnswers[idx]!=null)if(examAnswers[idx]==item.answerIndex.toString())item.marks else 0 else null}.sum()
                scope.launch{dao.saveExam(ExamAttemptEntity(bookId=bookId,chapterId=chapterId,score=objective.toDouble(),total=20.0,answersJson=answersJson(examAnswers)))}
                completeStage(scope,dao,bookId,chapterId,"EXAM",answersJson(examAnswers));feedback="Exam submitted. Objective: $objective / 20. Written responses worth 80 marks need review. $attempted of ${examItems.size} questions answered."
            })
        }
        Spacer(Modifier.height(10.dp))
    }
}
private fun answersJson(answers: Map<Int, String>): String {
    val json = JSONObject()
    answers.toSortedMap().forEach { (index, value) -> json.put(index.toString(), value) }
    return json.toString()
}

private fun parseAnswersJson(payload: String): Map<Int, String> {
    val json = JSONObject(payload)
    return json.keys().asSequence().mapNotNull { key -> key.toIntOrNull()?.let { it to json.optString(key) } }.toMap()
}

private fun completeStage(scope:kotlinx.coroutines.CoroutineScope,dao:EduDao,bookId:String,chapterId:String,stage:String,payload:String=""){scope.launch{
    dao.saveStage(StageProgressEntity(bookId,chapterId,stage,true,payload))
    val completed=(dao.stages(bookId,chapterId).filter{it.completed}.map{it.stage}+stage).toSet()
    val next=stages.firstOrNull{it !in completed} ?: "EXAM"
    dao.saveProgress(LearningProgressEntity(bookId,chapterId,completed.joinToString(","),next))
}}

@Composable private fun VideoLesson(ch:ChapterEntity,scenes:List<com.eduvista.max.learning.StudyFact>,scene:Int,onScene:(Int)->Unit,onSpeak:(String)->Unit,onComplete:()->Unit){
    var autoPlay by remember(ch.id){mutableStateOf(false)}
    val items=if(scenes.isEmpty())listOf(com.eduvista.max.learning.StudyFact("No selectable text was extracted for this chapter. A scanned PDF needs OCR before a lesson can be generated.",ch.startPage,0,"Unavailable")) else scenes
    LaunchedEffect(autoPlay,scene){if(autoPlay){delay(3200);if(scene<items.lastIndex)onScene(scene+1)else autoPlay=false}}
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top=8.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Text("AUTO-GENERATED ANIMATED LESSON",color=Mint,style=MaterialTheme.typography.labelMedium)
        Text("Scene ${scene+1} / ${items.size} · ${items[scene.coerceIn(items.indices)].kind}",color=Soft)
        Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(22.dp)){
            AnimatedContent(targetState=scene,label="lesson scene"){index->val item=items[index.coerceIn(items.indices)];Column(Modifier.fillMaxWidth().padding(22.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp)){
                Text(when(item.kind){"Formula"->"∑";"Definition"->"◈";"Date / number"->"◷";else->"✦"},style=MaterialTheme.typography.displayLarge,color=Blue)
                Text(item.kind.uppercase(),color=Mint,style=MaterialTheme.typography.labelLarge)
                Text(item.text,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.SemiBold)
                Text("Textbook page ${item.page}",color=Soft)
            }}
        }
        Text("This is a motion-based lesson generated from extracted textbook passages, not an AI-created MP4 video. The source text is preserved and cited by page.",color=Soft,style=MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedButton(onClick={onScene((scene-1).coerceAtLeast(0))},enabled=scene>0){Text("Previous")};Button(onClick={onSpeak(items[scene.coerceIn(items.indices)].text)}){Icon(Icons.Default.VolumeUp,null);Text(" Read aloud")};Button(onClick={onScene((scene+1).coerceAtMost(items.lastIndex))},enabled=scene<items.lastIndex){Text("Next")}}
        OutlinedButton(onClick={autoPlay=!autoPlay},modifier=Modifier.fillMaxWidth(),enabled=scenes.isNotEmpty()){Icon(if(autoPlay)Icons.Default.Pause else Icons.Default.PlayArrow,null);Text(if(autoPlay)"Pause auto lesson" else "Auto-play lesson") }
        LinearProgressIndicator(progress={(scene+1).toFloat()/items.size},modifier=Modifier.fillMaxWidth())
        Button(onClick=onComplete,modifier=Modifier.fillMaxWidth(),enabled=scenes.isNotEmpty()&&scene==items.lastIndex){Text("Complete lesson")}
    }
}

@Composable private fun NotesStage(ch:ChapterEntity,facts:List<com.eduvista.max.learning.StudyFact>,onComplete:()->Unit){
    var mode by remember{mutableStateOf("Quick")};var query by remember{mutableStateOf("")}
    val shown=facts.filter{it.text.contains(query,true)}
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top=8.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        Text("SMART NOTES & QUICK REVISION",color=Mint,style=MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(selected=mode=="Quick",onClick={mode="Quick"},label={Text("Quick Revision")});FilterChip(selected=mode=="Detailed",onClick={mode="Detailed"},label={Text("Detailed Notes")})}
        OutlinedTextField(query,{query=it},modifier=Modifier.fillMaxWidth(),placeholder={Text("Search this chapter")},leadingIcon={Icon(Icons.Default.Search,null)})
        if(mode=="Quick") facts.sortedByDescending{it.importance}.take(15).forEach{FactCard(it)} else shown.forEach{FactCard(it)}
        if(facts.isEmpty())Text("No selectable source text is available. OCR is needed for scanned pages.",color=Soft)
        Button(onClick=onComplete,modifier=Modifier.fillMaxWidth(),enabled=facts.isNotEmpty()){Text("I reviewed these notes — unlock MCQ")}
    }
}
@Composable private fun FactCard(f:com.eduvista.max.learning.StudyFact){Card(colors=CardDefaults.cardColors(containerColor=Panel)){Column(Modifier.padding(13.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Row(verticalAlignment=Alignment.CenterVertically){AssistChip(onClick={},label={Text(f.kind)});Spacer(Modifier.weight(1f));Text("Importance ${f.importance}/8",color=Mint,style=MaterialTheme.typography.labelSmall)};Text(f.text);Text("Source page ${f.page}",color=Soft,style=MaterialTheme.typography.bodySmall)}}}

@Composable private fun PracticeStage(title:String,questions:List<StudyQuestion>,index:Int,onIndex:(Int)->Unit,selected:Int,onSelected:(Int)->Unit,answer:String,onAnswer:(String)->Unit,onComplete:()->Unit){
    val q=questions.getOrNull(index)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top=8.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        Text("$title · SOURCE-BASED PRACTICE",color=Mint,style=MaterialTheme.typography.labelMedium)
        if(q==null)Text("Not enough selectable textbook text to generate practice questions. Extract a text-based PDF.",color=Soft)
        else {Text("Question ${index+1} of ${questions.size}",color=Soft);Text(q.prompt,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);q.options.forEachIndexed{i,opt->Card(onClick={onSelected(i)},colors=CardDefaults.cardColors(containerColor=if(selected==i)Color(0xFF29446D) else Panel)){Row(Modifier.padding(13.dp),verticalAlignment=Alignment.CenterVertically){RadioButton(selected==i,onClick={ {onSelected(i)} });Text(opt,Modifier.padding(start=8.dp))}}};if(selected>=0)Text(if(selected==q.answerIndex)"Correct — this matches the source." else "Not quite. Recheck the source passage before moving on.",color=if(selected==q.answerIndex)Mint else Color(0xFFFFB7C3));Text("Source: page ${q.page}",color=Soft,style=MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement=Arrangement.SpaceBetween,modifier=Modifier.fillMaxWidth()){OutlinedButton(onClick={onIndex((index-1).coerceAtLeast(0));onSelected(-1)},enabled=index>0){Text("Previous")};Button(onClick={onIndex((index+1).coerceAtMost(questions.lastIndex));onSelected(-1)},enabled=index<questions.lastIndex){Text("Next")}}
        }
        Button(onClick=onComplete,modifier=Modifier.fillMaxWidth(),enabled=questions.isNotEmpty()){Text("Finish MCQ practice")}
    }
}

@Composable private fun WrittenStage(title:String,questions:List<StudyQuestion>,answers:Map<Int,String>,onAnswer:(Int,String)->Unit,onComplete:()->Unit){
    var idx by remember(title){mutableIntStateOf(0)}
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top=8.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        Text(title.uppercase(),color=Mint,style=MaterialTheme.typography.labelMedium)
        if(questions.isEmpty())Text("No source text is available to build a question.",color=Soft) else {
            val q=questions[idx.coerceIn(questions.indices)]
            Text("Question ${idx+1} of ${questions.size} · ${q.marks} marks",color=Soft)
            Text(q.prompt,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
            Card(colors=CardDefaults.cardColors(containerColor=Panel)){Column(Modifier.padding(14.dp)){Text(q.source);Text("Source page ${q.page}",color=Soft,style=MaterialTheme.typography.bodySmall)}}
            OutlinedTextField(answers[idx].orEmpty(),{onAnswer(idx,it)},modifier=Modifier.fillMaxWidth().heightIn(min=150.dp),label={Text("Write your answer")},placeholder={Text("Write in your own words…")})
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedButton(onClick={idx=(idx-1).coerceAtLeast(0)},enabled=idx>0){Text("Previous")};OutlinedButton(onClick={idx=(idx+1).coerceAtMost(questions.lastIndex)},enabled=idx<questions.lastIndex){Text("Next question")}}
            Text("${answers.values.count{it.isNotBlank()}} of ${questions.size} answers saved",color=Soft,style=MaterialTheme.typography.bodySmall)
        }
        Button(onClick=onComplete,modifier=Modifier.fillMaxWidth(),enabled=questions.isNotEmpty()&&answers.values.any{it.isNotBlank()}){Text("Save answers & complete stage")}
    }
}

@Composable private fun ExamStage(questions:List<ExamItem>,started:Boolean,finished:Boolean,seconds:Int,index:Int,onIndex:(Int)->Unit,answers:Map<Int,String>,onAnswers:(Map<Int,String>)->Unit,onStart:()->Unit,onSubmit:()->Unit){
    val remaining=String.format(Locale.US,"%02d:%02d",seconds/60,seconds%60)
    if(!started){Column(Modifier.fillMaxSize().padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp),horizontalAlignment=Alignment.CenterHorizontally){Icon(Icons.Default.Timer,null,tint=Blue,modifier=Modifier.size(50.dp));Text("100-MARK CHAPTER EXAM",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold);Text("10 MCQ × 2 = 20 · 5 SQ × 4 = 20 · 3 CQ × 20 = 60 · 60 minutes",color=Soft);Text("MCQs are auto-scored from the extracted source. Written answers are saved but need teacher or self-review; the app will not invent marks for them.",color=Soft);if(questions.isEmpty())Text("This chapter does not contain enough distinct extracted facts for a full 100-mark paper. Review the notes or use a longer chapter.",color=Color(0xFFFFB7C3));Button(onClick=onStart,enabled=questions.size==18){Text("Start exam")}};return}
    if(finished){val objective=questions.mapIndexedNotNull{idx,q->if(q.type=="MCQ"&&answers[idx]!=null)if(answers[idx]==q.answerIndex.toString())q.marks else 0 else null}.sum();val written=questions.indices.count{questions[it].type!="MCQ"&& !answers[it].isNullOrBlank()};Column(Modifier.fillMaxSize().padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){Text("Exam submitted",style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold);Text("Objective: $objective / 20",style=MaterialTheme.typography.displaySmall,color=Mint);Text("Written answers submitted: $written / 8",color=Soft);Text("Written section: 80 marks. Review these answers with your teacher or marking guide. No automatic written marks have been fabricated.",color=Soft)};return}
    val q=questions.getOrNull(index)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top=8.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("100 MARK EXAM",color=Mint);Text(remaining,style=MaterialTheme.typography.titleLarge,color=if(seconds<300)Color(0xFFFF8B9C)else Color.White)}
        Text("Answered ${answers.size} / ${questions.size}",color=Soft)
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)){questions.indices.forEach{i->FilterChip(selected=i==index,onClick={onIndex(i)},label={Text("${i+1}")})}}
        if(q!=null){Text("${q.type} · ${q.marks} marks · Question ${index+1}",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text(q.prompt)
            if(q.type=="MCQ")q.options.forEachIndexed{i,opt->Card(onClick={onAnswers(answers+(index to i.toString()))},colors=CardDefaults.cardColors(containerColor=if(answers[index]==i.toString())Color(0xFF29446D)else Panel)){Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically){RadioButton(answers[index]==i.toString(),{onAnswers(answers+(index to i.toString()))});Text(opt,Modifier.padding(start=8.dp))}}}
            else OutlinedTextField(answers[index].orEmpty(),{onAnswers(answers+(index to it))},modifier=Modifier.fillMaxWidth().heightIn(min=170.dp),label={Text("Write your answer")},placeholder={Text("Write in your own words…")})
            Card(colors=CardDefaults.cardColors(containerColor=Panel)){Column(Modifier.padding(12.dp)){Text("Source passage",color=Mint);Text(q.source);Text("Textbook page ${q.page}",color=Soft,style=MaterialTheme.typography.bodySmall)}}
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){OutlinedButton(onClick={onIndex((index-1).coerceAtLeast(0))},enabled=index>0){Text("Previous")};Button(onClick={onIndex((index+1).coerceAtMost(questions.lastIndex))},enabled=index<questions.lastIndex){Text("Next")}}
        Button(onClick=onSubmit,modifier=Modifier.fillMaxWidth()){Text("Submit exam")}
    }
}
