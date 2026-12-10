package pt.rcmartins.antidle.main

import com.raquo.laminar.api.L.{u => _, _}
import com.raquo.laminar.nodes.ReactiveHtmlElement
import org.scalajs.dom.{HTMLDivElement, HTMLElement, HTMLSpanElement}
import pt.rcmartins.antidle.game.{BuildInfo, CarcassProgression, Constants}
import pt.rcmartins.antidle.game.ResourceIcons
import pt.rcmartins.antidle.game.UINumbersUtils.prettyNumberStr
import pt.rcmartins.antidle.game.Utils._

private[main] object SettingsView {
  import MainForm.{detailsTag, rememberDetails, summaryTag}

  private def statisticsDiv: ReactiveHtmlElement[HTMLElement] =
    detailsTag(
      className := "col-12 colony-statistics mb-3",
      rememberDetails("statistics"),
      summaryTag("Colony statistics"),
      small("Collected resources exclude overflow discarded at full storage."),
      children <-- statisticsData.signal.combineWith(unlocksSignal, explorationSignal).map {
        case (stats, unlocks, exploration) =>
          val rows = List(
            Some(
              ("Sugar collected", prettyNumberStr(stats.sugarU.thisRun), Some(ResourceIcons.Sugar))
            ),
            Option.when(unlocks.resources.showTunnelingSpace)(
              (
                "Tunneling space dug",
                prettyNumberStr(stats.tunnelingSpaceU.thisRun),
                Some(ResourceIcons.Tunneling)
              )
            ),
            Option.when(exploration.proteinDiscovered)(
              (
                "Protein collected",
                prettyNumberStr(stats.proteinU.thisRun),
                Some(ResourceIcons.Protein)
              )
            ),
            Option.when(unlocks.resources.showWater)(
              ("Water collected", prettyNumberStr(stats.waterU.thisRun), Some(ResourceIcons.Water))
            ),
            Option.when(unlocks.resources.showResin)(
              ("Resin collected", prettyNumberStr(stats.resinU.thisRun), Some(ResourceIcons.Resin))
            ),
            Option.when(unlocks.resources.showKnowledge)(
              (
                "Knowledge earned",
                prettyNumberStr(stats.knowledgeU.thisRun),
                Some(ResourceIcons.Knowledge)
              )
            ),
            Option.when(unlocks.tabs.exploreTabUnlocked)(
              ("Expeditions launched", stats.explorationsCount.thisRun.toString, None)
            ),
            Option.when(unlocks.tabs.exploreTabUnlocked)(
              ("Expeditions completed", stats.explorationsCompleted.thisRun.toString, None)
            ),
            Option.when(unlocks.tabs.exploreTabUnlocked)(
              (
                "Workers sent",
                prettyNumberStr(stats.explorationsWorkersSentU.thisRun),
                Some(ResourceIcons.Workers)
              )
            ),
            Option
              .when(unlocks.resources.showEggs)(
                ("Eggs raised", stats.eggsCount.thisRun.toString, Some(ResourceIcons.Eggs))
              ),
            Option.when(unlocks.resources.showSmallWorkers)(
              (
                "Small workers matured",
                stats.smallWorkersMatured.thisRun.toString,
                Some(ResourceIcons.SmallWorkers)
              )
            ),
            Option.when(unlocks.resources.showWorkers)(
              (
                "Workers matured",
                stats.workersMatured.thisRun.toString,
                Some(ResourceIcons.Workers)
              )
            ),
            Option.when(unlocks.resources.showScouts)(
              ("Scouts matured", stats.scoutsMatured.thisRun.toString, Some(ResourceIcons.Scouts))
            ),
            Option.when(unlocks.resources.showDaughterQueens)(
              (
                "Royal eggs raised",
                stats.royalEggsRaised.thisRun.toString,
                Some(ResourceIcons.Eggs)
              )
            ),
            Option.when(unlocks.resources.showDaughterQueens)(
              (
                "Daughter queens matured",
                stats.daughterQueensMatured.thisRun.toString,
                Some(ResourceIcons.Queens)
              )
            ),
            Option.when(unlocks.resources.showRepletes)(
              (
                "Repletes promoted",
                stats.repletesPromoted.thisRun.toString,
                Some(ResourceIcons.Repletes)
              )
            ),
            Option.when(unlocks.resources.showRepletes)(
              (
                "Repletes lost to aging",
                stats.repletesLostToAging.thisRun.toString,
                Some(ResourceIcons.Repletes)
              )
            ),
            Option.when(unlocks.resources.showWorkers)(
              ("Peak workers", stats.maxAliveWorkers.thisRun.toString, Some(ResourceIcons.Workers))
            ),
            Option.when(CarcassProgression.enabled && exploration.proteinDiscovered)(
              ("Carcasses retrieved", stats.carcassesRetrieved.thisRun.toString, None)
            ),
            Option.when(unlocks.resources.showWorkers)(
              (
                "Aging losses",
                (stats.workersLostToAging.thisRun.toLong + stats.scoutsLostToAging.thisRun + stats.repletesLostToAging.thisRun).toString,
                None
              )
            ),
            Option.when(stats.territoryDeaths.total > 0)(
              ("Territory combat losses", stats.territoryDeaths.thisRun.toString, None)
            ),
            Option.when(stats.territoryContests.total > 0)(
              ("Territory contests", stats.territoryContests.thisRun.toString, None)
            ),
            Option
              .when(stats.raidDeaths.total > 0)(
                ("Raid losses", stats.raidDeaths.thisRun.toString, None)
              ),
            Option.when(unlocks.resources.showWorkers)(
              ("Starvation losses", stats.starvationDeaths.thisRun.toString, None)
            ),
          ).flatten
          rows.map { case (label, value, icon) =>
            div(
              className := "statistic-row d-flex flex-wrap justify-content-between gap-3 py-1",
              span(
                className := "d-inline-flex align-items-center gap-1",
                icon.map(ResourceIcons.icon),
                label
              ),
              b(value)
            )
          }
      },
    )

  def buildVersion: ReactiveHtmlElement[HTMLSpanElement] =
    span(
      className := "build-version",
      "Build ",
      if (BuildInfo.commit == "development") span("development")
      else
        a(
          href := s"https://github.com/RCMartins-apps/AntIdle/commit/${BuildInfo.commit}",
          target := "_blank",
          rel := "noopener noreferrer",
          className := "text-body-secondary",
          title := (if (BuildInfo.modified) "Local build with uncommitted changes"
                    else "Source commit for this game build"),
          BuildInfo.label,
        ),
    )

  def clipboardFallback(backup: Signal[Option[String]]): ReactiveHtmlElement[HTMLDivElement] =
    div(
      className := "clipboard-fallback col-12 px-3 py-2",
      role := "status",
      display <-- backup.map(data => if (data.isDefined) "" else "none"),
      child.maybe <-- backup.map(
        _.map(data =>
          div(
            p(className := "mb-2", "Couldn’t copy the colony backup."),
            button(
              typ := "button",
              className := "btn btn-outline-primary",
              "Download backup",
              onClick --> (_ => SettingsActions.downloadBackup(data))
            )
          )
        )
      )
    )

  def render(
      manualSave: () => Unit,
      load: () => Unit,
      exportColony: () => Unit,
      failedBackup: Signal[Option[String]],
      downloadBackup: () => Unit,
      resetInterface: () => Unit
  ): ReactiveHtmlElement[HTMLDivElement] = {
    def settingsButton(
        name: String,
        onClickF: () => Unit,
        buttonClass: String = "btn-primary",
    ): ReactiveHtmlElement[HTMLDivElement] =
      div(
        className := "col-6 px-3 py-2 d-grid",
        button(
          className := "btn fs-4",
          className := buttonClass,
          `type` := "button",
          name,
          onClick --> { _ => onClickF() }
        ),
      )

    div(
      className := "row",
      div(
        className := "settings-build col-12 px-3 py-2 small text-body-secondary",
        buildVersion,
        div(
          className := "balance-version",
          s"Balance ${pt.rcmartins.antidle.game.balance.BalanceIdentity.current}"
        )
      ),
      statisticsDiv,
      settingsButton("Manual Save", manualSave),
      div(
        className := "col-12 px-3 py-2",
        role := "group",
        aria.labelledBy := "autosave-label",
        div(idAttr := "autosave-label", className := "mb-1", "Autosave"),
        div(
          className := "d-grid gap-1",
          styleAttr := "grid-template-columns: repeat(4, minmax(0, 1fr))",
          allSaveModes.map { saveMode =>
            val selected = autoSaveMode.signal.map(_ == saveMode).distinct
            button(
              className := "btn px-1",
              className <-- selected.map(if (_) "btn-primary active" else "btn-secondary"),
              aria.pressed <-- selected.map(_.toString),
              minHeight.px := 44,
              typ := "button",
              saveMode match {
                case 0           => "Off"
                case t if t < 60 => s"${t}s"
                case t           => s"${t / 60}m"
              },
              onClick --> { _ => autoSaveMode.set(saveMode) }
            )
          }
        ),
      ),
      settingsButton("Load", load),
      settingsButton("Export", exportColony),
      clipboardFallback(failedBackup),
      settingsButton("Download backup", downloadBackup),
      settingsButton(
        "Reset interface preferences",
        resetInterface,
        buttonClass = "btn-outline-secondary"
      ),
      div(
        className := "col-6 px-3 py-2 d-grid",
        button(
          className := "btn btn-primary fs-4",
          typ := "button",
          dataAttr("bs-toggle") := "modal",
          dataAttr("bs-target") := s"#${Constants.ImportModalId}",
          "Import",
        ),
      ),
      div(
        className := "col-6 px-3 py-2 d-grid",
        button(
          className := "btn btn-danger fs-4",
          typ := "button",
          dataAttr("bs-toggle") := "modal",
          dataAttr("bs-target") := s"#${Constants.NewGameModalId}",
          "Hard Reset",
        ),
      ),
    )
  }

}
