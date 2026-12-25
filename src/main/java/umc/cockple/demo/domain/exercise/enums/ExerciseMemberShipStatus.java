package umc.cockple.demo.domain.exercise.enums;

public enum ExerciseMemberShipStatus {
    PARTY_MEMBER,
    EXTERNAL_PARTICIPANT,
    GUEST;

    public static ExerciseMemberShipStatus ofParticipant(boolean isPartyMember) {
        return isPartyMember ? PARTY_MEMBER : EXTERNAL_PARTICIPANT;
    }
}
