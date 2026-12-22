package com.eduvista.max.learning

import com.eduvista.max.data.ChapterEntity

data class StudyFact(val text:String,val page:Int,val importance:Int,val kind:String)
data class StudyQuestion(val id:String,val type:String,val prompt:String,val source:String,val page:Int,val options:List<String> = emptyList(),val answerIndex:Int = -1,val marks:Int = 0)
data class ExamItem(val type:String,val prompt:String,val source:String,val page:Int,val marks:Int,val options:List<String> = emptyList(),val answerIndex:Int = -1)

object StudyEngine {
    private val definition = Regex("(?i)(\\bis\\b|\\bare\\b|\\bmeans\\b|\\bdefined as\\b|হলো|বলতে বোঝায়|বলে)")
    private val formula = Regex("[=±×÷√∑π%]|\\b[A-Za-z]+\\s*=\\s*[-+0-9]")
    private val number = Regex("\\b(\\d{2,4}|[০-৯]{2,4})\\b")
    private val importanceWords = Regex("(?i)important|key|main|প্রধান|গুরুত্বপূর্ণ|সংজ্ঞা|কারণ|ফলাফল|বৈশিষ্ট্য|উদাহরণ")

    fun facts(chapter:ChapterEntity):List<StudyFact> {
        var currentPage=chapter.startPage
        return chapter.text.lines().mapNotNull { raw ->
            val marker=Regex("\\[Page ([0-9০-৯]+)\\]", RegexOption.IGNORE_CASE).find(raw)
            if(marker!=null){
                val normalized = marker.groupValues[1].map { ch -> if (ch in '০'..'৯') ('0'.code + (ch.code - '০'.code)).toChar() else ch }.joinToString("")
                currentPage=normalized.toIntOrNull()?:currentPage
                null
            }
            else {
                val line=raw.trim().removePrefix("•").trim()
                if(line.length<24)null else {
                    val kind=when{formula.containsMatchIn(line)->"Formula";definition.containsMatchIn(line)->"Definition";number.containsMatchIn(line)->"Date / number";line.endsWith("?")||line.endsWith("？")->"Question clue";else->"Key idea"}
                    var score=1
                    if(kind=="Formula")score+=4
                    if(kind=="Definition")score+=4
                    if(kind=="Date / number")score+=2
                    if(line.length in 45..220)score+=1
                    if(importanceWords.containsMatchIn(line))score+=2
                    StudyFact(line,currentPage,score.coerceAtMost(8),kind)
                }
            }
        }.distinctBy{it.text}.sortedWith(compareByDescending<StudyFact>{it.importance}.thenBy{it.page})
    }

    fun questions(chapter:ChapterEntity):List<StudyQuestion> {
        val source=facts(chapter).take(80)
        if(source.isEmpty())return emptyList()
        val all=source.map{it.text}.distinct()
        return source.mapIndexed{i,fact->
            val distractors=all.filter{it!=fact.text}.shuffled().take(3)
            val options=(listOf(fact.text)+distractors).shuffled()
            val prompt=when(fact.kind){"Formula"->"Which statement or expression is found in the textbook?";"Definition"->"Which statement correctly matches the textbook definition?";"Date / number"->"Which fact is stated in the textbook passage?";else->"Which statement is directly supported by the textbook passage?"}
            StudyQuestion("${chapter.id}-mcq-$i","MCQ",prompt,fact.text,fact.page,options,options.indexOf(fact.text),5)
        }
    }
    fun shortQuestions(chapter:ChapterEntity):List<StudyQuestion> = facts(chapter).take(8).mapIndexed{i,f->
        val prompt=when(f.kind){"Definition"->"Define or explain the following idea in your own words.";"Formula"->"Write the expression and explain what it represents.";"Date / number"->"State the important fact and explain its context.";else->"Briefly explain the following key point."}
        StudyQuestion("${chapter.id}-sq-$i","SQ",prompt,f.text,f.page,marks=2)
    }
    fun creativeQuestions(chapter:ChapterEntity):List<StudyQuestion> = facts(chapter).take(5).mapIndexed{i,f->
        StudyQuestion("${chapter.id}-cq-$i","CQ","(a) Identify the main idea. (b) Explain it using the textbook. (c) Apply it to a suitable example or situation.",f.text,f.page,marks=10)
    }

    fun exam(chapter:ChapterEntity):List<ExamItem> {
        val source=facts(chapter)
        // Do not pad a short chapter with invented or repeated questions.
        if(source.size < 18)return emptyList()
        val mcq=questions(chapter).take(10).map{ExamItem("MCQ",it.prompt,it.source,it.page,2,it.options,it.answerIndex)}
        val sq=shortQuestions(chapter).take(5).map{ExamItem("SQ",it.prompt,it.source,it.page,4)}
        val cq=creativeQuestions(chapter).take(3).map{ExamItem("CQ",it.prompt,it.source,it.page,20)}
        return mcq+sq+cq
    }
    fun quickRevision(chapter:ChapterEntity):String=buildString{
        appendLine("QUICK REVISION — ${chapter.title}")
        appendLine("Source-based key points. Check each page reference in your textbook.")
        facts(chapter).take(15).forEachIndexed{i,f->appendLine("${i+1}. [${f.kind}] ${f.text} (p. ${f.page})")}
        if(isBlank())appendLine("No selectable textbook text is available for this chapter.")
    }
    fun stageUnlocked(stage:String,completed:Set<String>):Boolean{
        val order=listOf("VIDEO","NOTES","MCQ","SQ","CQ","EXAM");val index=order.indexOf(stage)
        return index>=0&&(index==0||order.take(index).all{it in completed})
    }
}
