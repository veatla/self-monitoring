package com.dadada.self_monitoring.data

/** Today's or a past record, with today's task list aligned to the current settings. */
fun buildRecord(date: String, existing: DayRecord?, settings: Settings, today: String = today()): DayRecord {
  val record = existing ?: DayRecord(date)
  // Past and completed days keep the tasks they were done with, so changing
  // the settings does not rewrite history.
  val followsSettings = existing == null || (date == today && record.status != DONE)
  if (!followsSettings) return record
  val usual = settings.tasks.map { t ->
    DayTask(t.id, t.title, t.count, done = record.tasks.any { it.id == t.id && !it.extra && it.done })
  }
  // Exercises added for this day only survive the realignment.
  return record.copy(tasks = usual + record.tasks.filter { it.extra })
}

fun allDone(record: DayRecord) = record.tasks.isNotEmpty() && record.tasks.all { it.done }

fun isOpen(status: String?) = status != DONE && status != SKIPPED

fun checkWeight(weight: Double?) {
  require(weight == null || weight in 20.0..400.0) { "Вес должен быть от 20 до 400 кг" }
}

/**
 * Day-level rules over the database. `IllegalArgumentException` messages are meant
 * for the user.
 */
class Days(private val db: Db, private val settings: () -> Settings) {
  fun todayRecord(): DayRecord = record(today())

  fun record(date: String): DayRecord = buildRecord(date, db.getDay(date), settings())

  private fun save(record: DayRecord): DayRecord {
    val saved = record.copy(updatedAt = System.currentTimeMillis())
    db.upsertDay(saved)
    return saved
  }

  @Synchronized
  fun setTaskDone(id: String, done: Boolean): DayRecord {
    val r = todayRecord()
    return save(r.copy(tasks = r.tasks.map { if (it.id == id) it.copy(done = done) else it }))
  }

  /** Adds an exercise to today only. */
  @Synchronized
  fun addExtraTask(title: String, count: Int): DayRecord {
    require(title.isNotBlank()) { "Введите название упражнения" }
    require(count > 0) { "Количество должно быть больше нуля" }
    val r = todayRecord()
    val task = DayTask("extra-${System.currentTimeMillis()}", title.trim(), count, done = false, extra = true)
    return save(r.copy(tasks = r.tasks + task))
  }

  @Synchronized
  fun removeExtraTask(id: String): DayRecord {
    val r = todayRecord()
    return save(r.copy(tasks = r.tasks.filterNot { it.extra && it.id == id }))
  }

  /** `status` is [DONE] (requires every task done) or [SKIPPED]. */
  @Synchronized
  fun finalize(status: String, weightKg: Double? = null, comment: String? = null): DayRecord {
    checkWeight(weightKg)
    val r = todayRecord()
    require(status != DONE || allDone(r)) { "Не все упражнения отмечены" }
    return save(r.copy(status = status, weightKg = weightKg ?: r.weightKg, comment = comment ?: r.comment))
  }

  /** Notification button "Сделал": marks every task and the day as done. */
  @Synchronized
  fun completeAll(): DayRecord {
    val r = todayRecord()
    save(r.copy(tasks = r.tasks.map { it.copy(done = true) }))
    return finalize(DONE)
  }

  @Synchronized
  fun saveNotes(date: String, weightKg: Double?, comment: String): DayRecord {
    checkWeight(weightKg)
    return save(record(date).copy(weightKg = weightKg, comment = comment))
  }

  /** Manual status change from the calendar. */
  @Synchronized
  fun setStatus(date: String, status: String): DayRecord {
    require(status == PENDING || status == DONE || status == SKIPPED) { "Неизвестный статус" }
    return save(record(date).copy(status = status))
  }
}
