package pt.rcmartins.antidle.main

import org.scalajs.dom
import org.scalajs.dom.HTMLAnchorElement
import pt.rcmartins.antidle.game.Utils.actionUpdater
import pt.rcmartins.antidle.game.saves.SaveLoad

import scala.scalajs.concurrent.JSExecutionContext.queue
import scala.scalajs.js
import scala.util.{Failure, Success, Try}
import scala.util.chaining.scalaUtilChainingOps

private[main] object SettingsActions {
  def manualSave(notify: String => Unit): Unit =
    SaveLoad.withWriteLock {
      actionUpdater.writer.onNext(
        _.tap(SaveLoad.saveToLocalStorage(_).fold(SaveLoad.showError, _ => notify("Game Saved!")))
      )
    }

  def load(): Unit =
    SaveLoad.loadFromLocalStorage().fold(SaveLoad.showError, SaveLoad.restore(_, manual = true))

  def exportColony(notify: String => Unit, failed: String => Unit): Unit =
    actionUpdater.writer.onNext {
      _.tap { allData =>
        val dataStr = SaveLoad.saveString(allData)
        Try(Option(dom.window.navigator.clipboard).map(_.writeText(dataStr).toFuture)) match {
          case Success(Some(write)) =>
            write.onComplete {
              case Success(_) => notify("Exported to clipboard!")
              case Failure(_) => failed(dataStr)
            }(queue)
          case _ => failed(dataStr)
        }
      }
    }

  def downloadColonyBackup(): Unit =
    actionUpdater.writer.onNext {
      _.tap { allData =>
        downloadBackup(SaveLoad.saveString(allData))
      }
    }

  def downloadBackup(dataStr: String): Unit = {
    val blob = new dom.Blob(js.Array(dataStr))
    val url = dom.URL.createObjectURL(blob)
    val link = dom.document.createElement("a").asInstanceOf[HTMLAnchorElement]
    link.href = url
    link.download = "antidle-colony.save.txt"
    dom.document.body.appendChild(link)
    link.click()
    link.remove()
    scala.scalajs.js.timers.setTimeout(1000)(dom.URL.revokeObjectURL(url))
  }

}
