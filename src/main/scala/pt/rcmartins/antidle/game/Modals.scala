package pt.rcmartins.antidle.game

import com.raquo.laminar.api.L.{u => _, _}
import com.raquo.laminar.nodes.ReactiveHtmlElement
import org.scalajs.dom._
import pt.rcmartins.antidle.game.UIUtils.DataBSDismissAttr
import pt.rcmartins.antidle.game.saves.SaveLoad
import pt.rcmartins.antidle.model.{AllData, WorldData}

object Modals {

  def importModal()(implicit owner: Owner): ReactiveHtmlElement[HTMLDivElement] = {
    val dataVar: Var[String] = Var("")
    val fileSource = Var(Option.empty[(String, String)])
    val reading = Var(false)
    val fileError = Var(Option.empty[String])
    case class ImportPreview(incoming: AllData, destination: Boolean, current: String)
    val preview = Var(Option.empty[ImportPreview])
    val submitting = Var(false)
    val modalError = Var(Option.empty[String])

    def identity(data: AllData): String = {
      val generation = data.ants.lineage.foundings.toLong + 1
      val workers = data.ants.totalWorkersCount
      s"Generation $generation · $workers ${if (workers == 1) "worker" else "workers"}"
    }

    def prepare(destination: Boolean): Unit = {
      val raw = fileSource.now().fold(dataVar.now())(_._2)
      SaveLoad.decode(raw) match {
        case Left(error)     => modalError.set(Some(error.message))
        case Right(incoming) =>
          Utils.useSignalValue[AllData](
            Utils.snapshotSignal,
            data => {
              val current =
                if (destination == SaveLoad.inPlaytest) identity(data)
                else
                  SaveLoad.previewSavedSlot(destination) match {
                    case Right(loaded)          => identity(loaded.data)
                    case Left(SaveLoad.Missing) => "Empty slot"
                    case Left(error)            => error.message
                  }
              modalError.set(None)
              preview.set(Some(ImportPreview(incoming, destination, current)))
            }
          )
      }
    }

    def confirm(pending: ImportPreview): Unit = {
      val switchSlot = pending.destination != SaveLoad.inPlaytest
      val next = if (switchSlot) Option(window.open("about:blank", "_blank")) else None
      if (switchSlot && next.isEmpty) {
        modalError.set(Some("Allow this site to open a playtest tab and try again."))
        return
      }
      next.foreach(_.opener = null)
      submitting.set(true)
      modalError.set(None)
      def failed(message: String): Unit = {
        next.foreach(_.close())
        submitting.set(false)
        modalError.set(Some(message))
      }
      SaveLoad.withWriteLock(
        {
          SaveLoad.saveImportedColony(pending.incoming, pending.destination) match {
            case Left(error) => failed(error.message)
            case Right(_)    =>
              submitting.set(false)
              fileSource.set(None)
              dataVar.set("")
              document.getElementById("close-import").asInstanceOf[HTMLButtonElement].click()
              next match {
                case Some(tab) => tab.location.href = SaveLoad.slotUrl(playtest = true)
                case None      => SaveLoad.reloadDataFromLoadedSave(pending.incoming)
              }
          }
        },
        () => failed(SaveLoad.Unwritable.message)
      )
    }
    def readFile(file: File): Unit = {
      val reader = new FileReader()
      reading.set(true)
      fileError.set(None)
      modalError.set(None)
      fileSource.set(None)
      dataVar.set("")
      reader.onload = _ => {
        fileSource.set(Some(file.name -> reader.result.asInstanceOf[String]))
        reading.set(false)
      }
      reader.onerror = _ => {
        fileError.set(Some("The backup file could not be read."))
        reading.set(false)
      }
      reader.readAsText(file)
    }
    div(
      className := "modal fade",
      idAttr := Constants.ImportModalId,
      aria.labelledBy := "import-modal-title",
      onMountCallback { ctx =>
        val modal = ctx.thisNode.ref
        modal.addEventListener(
          "hidden.bs.modal",
          (_: Event) => {
            preview.set(None)
            modalError.set(None)
          }
        )
        modal.addEventListener(
          "shown.bs.modal",
          (_: Event) =>
            modal.querySelector("#colony-save-data").asInstanceOf[HTMLTextAreaElement].focus()
        )
      },
      tabIndex(-1),
      div(
        className("modal-dialog modal-lg"),
        div(
          className := "modal-content",
          div(
            className := "modal-header",
            h5(idAttr := "import-modal-title", className := "modal-title", "Import"),
            button(
              typ("button"),
              className("btn-close"),
              idAttr := "close-import",
              aria.label := "Close import",
              DataBSDismissAttr("modal"),
              minHeight.px := 44,
              minWidth.px := 44,
            ),
          ),
          div(
            className := "modal-body",
            child.maybe <-- modalError.signal.map(
              _.map(message => p(className := "text-danger", role := "alert", message))
            ),
            div(
              display <-- preview.signal.map(value => if (value.isEmpty) "" else "none"),
              label(forId := "colony-backup-file", className := "form-label", "Import file"),
              input(
                idAttr := "colony-backup-file",
                typ := "file",
                className := "form-control mb-2",
                disabled <-- reading.signal,
                inContext { element =>
                  onChange --> { _ =>
                    val files = element.ref.files
                    if (files != null && files.length > 0) readFile(files(0))
                    element.ref.value = ""
                  }
                }
              ),
              child.maybe <-- fileError.signal.map(
                _.map(message => p(className := "text-danger", role := "alert", message))
              ),
              child.maybe <-- fileSource.signal.map(
                _.map { case (name, _) =>
                  p(
                    className := "small text-body-secondary text-break",
                    role := "status",
                    s"Selected: $name"
                  )
                }
              ),
              label(
                forId := "colony-save-data",
                className := "form-label",
                "Paste save data"
              ),
              textArea(
                idAttr := "colony-save-data",
                className := "form-control",
                placeholder := "Save data",
                rows := 10,
                cols := 50,
                value <-- dataVar.signal,
                disabled <-- reading.signal,
              ).amendThis { elem =>
                onInput --> { _ =>
                  fileSource.set(None)
                  fileError.set(None)
                  modalError.set(None)
                  dataVar.set(elem.ref.value)
                }
              }
            )
          ),
          child.maybe <-- preview.signal.map(_.map { pending =>
            div(
              className := "modal-body pt-0",
              h6(
                "Review backup",
                tabIndex(-1),
                onMountCallback(ctx => ctx.thisNode.ref.focus())
              ),
              dl(
                className := "mb-0 small",
                dt("Current colony"),
                dd(pending.current),
                dt("Incoming backup"),
                dd(identity(pending.incoming)),
                dt("Destination"),
                dd(
                  if (pending.destination) "Playtest slot" else "Active colony"
                )
              )
            )
          }),
          child <-- preview.signal.map {
            case None =>
              div(
                className := "modal-footer",
                button(
                  typ := "button",
                  className := "btn btn-secondary",
                  minHeight.px := 44,
                  disabled <-- reading.signal,
                  onClick --> (_ => prepare(SaveLoad.inPlaytest)),
                  "Preview import"
                ),
                Option.when(!SaveLoad.inPlaytest)(
                  button(
                    typ := "button",
                    className := "btn btn-primary",
                    minHeight.px := 44,
                    disabled <-- reading.signal,
                    onClick --> (_ => prepare(destination = true)),
                    "Preview playtest import"
                  )
                )
              )
            case Some(pending) =>
              div(
                className := "modal-footer",
                button(
                  typ := "button",
                  className := "btn btn-secondary",
                  minHeight.px := 44,
                  disabled <-- submitting.signal,
                  onClick --> { _ =>
                    preview.set(None)
                    modalError.set(None)
                    document
                      .getElementById("colony-save-data")
                      .asInstanceOf[HTMLTextAreaElement]
                      .focus()
                  },
                  "Back"
                ),
                button(
                  typ := "button",
                  className := "btn btn-primary",
                  minHeight.px := 44,
                  disabled <-- submitting.signal,
                  onClick --> (_ => confirm(pending)),
                  if (!pending.destination) "Replace active colony"
                  else if (SaveLoad.inPlaytest) "Replace playtest colony"
                  else "Import and open playtest tab"
                )
              )
          }
        )
      )
    )
  }

  def newGameModal(): ReactiveHtmlElement[HTMLDivElement] = {
    div(
      className := "modal fade",
      idAttr := Constants.NewGameModalId,
      aria.labelledBy := "reset-modal-title",
      aria.describedBy := "reset-modal-warning",
      onMountCallback { ctx =>
        val modal = ctx.thisNode.ref
        modal.addEventListener(
          "shown.bs.modal",
          (_: Event) =>
            modal.querySelector("#cancel-hard-reset").asInstanceOf[HTMLButtonElement].focus()
        )
      },
      tabIndex(-1),
      div(
        className("modal-dialog modal-lg"),
        div(
          className := "modal-content",
          div(
            className := "modal-header",
            h5(idAttr := "reset-modal-title", className := "modal-title", "Hard Reset"),
            button(
              typ("button"),
              className("btn-close"),
              aria.label := "Close hard reset",
              DataBSDismissAttr("modal"),
            ),
          ),
          div(
            className := "modal-body",
            idAttr := "reset-modal-warning",
            p(b("Resets EVERYTHING and starts a new game.")),
            p(b("This is not a prestige reset!")),
            p("Are you sure you want to continue?"),
          ),
          div(
            className := "modal-footer",
            button(
              idAttr := "cancel-hard-reset",
              typ := "button",
              className := "btn btn-secondary",
              DataBSDismissAttr("modal"),
              "Cancel"
            ),
            button(
              typ := "button",
              className := "btn btn-danger",
              DataBSDismissAttr("modal"),
              onClick --> { _ =>
                val newAllData: AllData =
                  AllData.initial.copy(world = WorldData.initial(System.currentTimeMillis()))
                SaveLoad.withWriteLock {
                  SaveLoad
                    .resetLocalStorage(newAllData)
                    .fold(
                      SaveLoad.showError,
                      _ => SaveLoad.reloadDataFromLoadedSave(newAllData, Some("New Game Started!"))
                    )
                }
              },
              "Confirm",
            )
          )
        )
      )
    )
  }

}
