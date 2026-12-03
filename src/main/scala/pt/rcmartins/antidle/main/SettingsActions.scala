package pt.rcmartins.antidle.main

import org.scalajs.dom
import org.scalajs.dom.HTMLAnchorElement
import pt.rcmartins.antidle.game.Utils.actionUpdater
import pt.rcmartins.antidle.game.saves.SaveLoad

import scala.scalajs.concurrent.JSExecutionContext.queue
import scala.scalajs.js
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

  def exportColony(notify: String => Unit): Unit =
    actionUpdater.writer.onNext {
      _.tap { allData =>
        val dataStr = SaveLoad.saveString(allData)
        Option(dom.window.navigator.clipboard).foreach(
          _.writeText(dataStr).toFuture.map(_ => notify("Exported to clipboard!"))(queue)
        )
      }
    }

  def downloadColonyBackup(): Unit =
    actionUpdater.writer.onNext {
      _.tap { allData =>
        val blob = new dom.Blob(js.Array(SaveLoad.saveString(allData)))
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

}
