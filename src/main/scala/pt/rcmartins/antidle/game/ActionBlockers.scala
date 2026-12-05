package pt.rcmartins.antidle.game

import pt.rcmartins.antidle.game.Constants._
import pt.rcmartins.antidle.model._

/** Presentation only: the action's engine predicate remains authoritative. */
object ActionBlockers {
  sealed abstract class Kind(
      val label: String,
      val icon: Option[ResourceIcons.ResourceIcon] = None,
      val shortage: Option[String] = None
  )

  object Kind {
    sealed abstract class Resource(label: String, icon: ResourceIcons.ResourceIcon)
        extends Kind(label, Some(icon))

    case object Sugar extends Resource("sugar", ResourceIcons.Sugar)
    case object Protein extends Resource("protein", ResourceIcons.Protein)
    case object Water extends Resource("water", ResourceIcons.Water)
    case object Resin extends Resource("resin", ResourceIcons.Resin)
    case object Tunneling extends Resource("tunneling space", ResourceIcons.Tunneling)
    case object Knowledge extends Resource("knowledge", ResourceIcons.Knowledge)
    case object Workers extends Kind("workers", Some(ResourceIcons.Workers))
    case object Scouts extends Kind("scouts", Some(ResourceIcons.Scouts))
    case object ScoutGuide extends Kind("scout guide")
    case object BroodPlaces extends Kind("brood places", Some(ResourceIcons.Eggs))
    case object ColonySlots
        extends Kind("colony slots", Some(ResourceIcons.Colony), Some("No free colony slots"))

    case object MissionSlots extends Kind("mission slots", shortage = Some("No free mission slots"))
    case object CarcassSlots extends Kind("carcass slots", shortage = Some("Carcass storage full"))
    case object RoyalBroodPlaces
        extends Kind("royal brood places", shortage = Some("No free royal brood places"))

    case object RepleteSlots
        extends Kind("replete slots", Some(ResourceIcons.Repletes), Some("No free replete slots"))

    case object AphidPlaces extends Kind("aphid places", shortage = Some("Needs aphid housing"))
    case object PartyWorkers
        extends Kind(
          "party workers",
          Some(ResourceIcons.Workers),
          Some("Needs a larger worker crew")
        )

  }

  case class Requirement(
      kind: Kind,
      available: Long,
      required: Long = u,
      maximum: Option[Long] = None,
      isCost: Boolean = false,
      displayLabel: Option[String] = None
  ) {
    def label: String = displayLabel.getOrElse(kind.label)
    def isResource: Boolean = kind.isInstanceOf[Kind.Resource]
    def capacityTooLow: Boolean = available < required && maximum.exists(_ < required)
  }

  case class Feedback(message: String, duplicatesCost: Boolean = false)

  def availableWorkers(ants: AntsData, required: Long): Requirement =
    Requirement(
      Kind.Workers,
      ants.availableWorkersCount,
      required,
      displayLabel = Some(ants.availableWorkersLabel)
    )

  def resourceCosts(cost: ActionCost, resources: BasicResources): List[Requirement] =
    List(
      (Kind.Sugar, resources.sugar, cost.sugar),
      (Kind.Protein, resources.protein, cost.protein),
      (Kind.Water, resources.water, cost.water),
      (Kind.Resin, resources.resin, cost.resin),
      (Kind.Tunneling, resources.tunnelingSpace, cost.tunnelingSpace),
      (Kind.Knowledge, resources.knowledge, cost.knowledge)
    ).collect {
      case (kind, resource, amount) if amount > 0L =>
        Requirement(
          kind,
          resource.amount,
          amount,
          Option.when(resource.isLimited)(resource.maxAmount),
          isCost = true
        )
    }

  def missing(requirement: Requirement): Option[String] =
    Option.when(requirement.available < requirement.required)(
      requirement.kind.shortage.getOrElse(s"Needs ${requirement.label}")
    )

  private def shortage(requirements: List[Requirement]): Option[Feedback] =
    requirements.iterator
      .flatMap { requirement =>
        missing(requirement).map(Feedback(_, requirement.isResource && requirement.isCost))
      }
      .nextOption()

  private def capacityShortage(requirement: Requirement): Option[Feedback] =
    Option.when(requirement.capacityTooLow)(
      Feedback(s"${requirement.label.capitalize} capacity too low")
    )

  def assignment(ants: AntsData, nest: NestAttributes, task: AntTask): Option[String] =
    if (ants.effectiveDefaultTask.contains(task)) Some("Assigned automatically")
    else if (ants.taskWorkers(task) >= DefaultWorkerAssignment.availableCapacity(ants, task, nest))
      Some("No free task places")
    else Option.when(ants.availableWorkersCount < u)(s"Needs ${ants.availableWorkersLabel}")

  def reason(
      enabled: Boolean,
      cost: ActionCost,
      resources: BasicResources,
      ants: AntsData,
      requirements: List[Requirement],
      specific: Option[String] = None
  ): Option[Feedback] =
    if (enabled) None
    else {
      val costs = resourceCosts(cost, resources) :+ availableWorkers(ants, cost.idleWorkers)
      specific
        .map(Feedback(_))
        .orElse(requirements.iterator.flatMap(capacityShortage).nextOption())
        .orElse(shortage(requirements))
        .orElse(costs.iterator.flatMap(capacityShortage).nextOption())
        .orElse(shortage(costs))
    }

}
