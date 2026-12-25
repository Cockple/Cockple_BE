package umc.cockple.demo.domain.exercise.domain;

import jakarta.persistence.*;
import lombok.*;
import umc.cockple.demo.domain.exercise.enums.ExerciseMemberShipStatus;
import umc.cockple.demo.domain.exercise.service.command.model.ExerciseCreateCommand;
import umc.cockple.demo.domain.exercise.service.command.model.ExerciseUpdateAddressCommand;
import umc.cockple.demo.domain.exercise.service.command.model.ExerciseUpdateCommand;
import umc.cockple.demo.domain.game.domain.GameBoard;
import umc.cockple.demo.domain.game.domain.GameBoardMember;
import umc.cockple.demo.domain.member.domain.Member;
import umc.cockple.demo.domain.party.domain.Party;
import umc.cockple.demo.global.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Entity
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Getter
public class Exercise extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JoinColumn(name = "addr_id")
    @OneToOne(fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
    private ExerciseAddr exerciseAddr;

    @JoinColumn(name = "party_id")
    @ManyToOne(fetch = FetchType.LAZY)
    private Party party;

    @JoinColumn(name = "game_board_id", nullable = false, unique = true)
    @OneToOne(fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true, optional = false)
    @Builder.Default
    private GameBoard gameBoard = GameBoard.create();

    @Column(name = "game_host_id", nullable = false)
    private Long gameHostId;

    @Column(nullable = false)
    private LocalDate date; // 운동 날짜

    @Column(nullable = false)
    private LocalTime startTime;

    private LocalTime endTime;

    @Column(nullable = false)
    private Integer maxCapacity;

    @Column(nullable = false)
    private Boolean partyGuestAccept;

    @Column(nullable = false)
    private Boolean outsideGuestAccept;

    private String notice;

    @OneToMany(mappedBy = "exercise", cascade = CascadeType.ALL)
    @Builder.Default
    private List<Guest> addresses = new ArrayList<>();

    @OneToMany(mappedBy = "exercise", cascade = CascadeType.ALL)
    @Builder.Default
    private List<ExerciseParticipation> participations = new ArrayList<>();

    @OneToMany(mappedBy = "exercise", cascade = CascadeType.ALL)
    @Builder.Default
    private List<Guest> guests = new ArrayList<>();

    public static Exercise create(
            ExerciseAddr exerciseAddr,
            ExerciseCreateCommand command,
            Long gameHostId) {
        return Exercise.builder()
                .exerciseAddr(exerciseAddr)
                .date(command.date())
                .startTime(command.startTime())
                .endTime(command.endTime())
                .maxCapacity(command.maxCapacity())
                .partyGuestAccept(command.partyGuestAccept())
                .outsideGuestAccept(command.outsideGuestAccept())
                .notice(command.notice())
                .gameHostId(gameHostId)
                .build();
    }

    public void updateExerciseInfo(ExerciseUpdateCommand command) {
        if (command.date() != null) {
            this.date = command.date();
        }
        if (command.startTime() != null) {
            this.startTime = command.startTime();
        }
        if (command.endTime() != null) {
            this.endTime = command.endTime();
        }
        if (command.maxCapacity() != null) {
            this.maxCapacity = command.maxCapacity();
        }
        if (command.partyGuestAccept() != null) {
            this.partyGuestAccept = command.partyGuestAccept();
        }
        if (command.outsideGuestAccept() != null) {
            this.outsideGuestAccept = command.outsideGuestAccept();
        }
        if (command.notice() != null) {
            this.notice = command.notice();
        }
    }

    public void updateExerciseAddr(ExerciseUpdateAddressCommand command) {
        if (this.exerciseAddr != null && command != null) {
            this.exerciseAddr.updateAddress(command);
        }
    }

    public void changeGameHost(Long gameHostId) {
        this.gameHostId = gameHostId;
    }

    public Integer getNowCapacity() {
        return participations.size() + guests.size();
    }

    public boolean isOverCapacity() {
        return getNowCapacity() > maxCapacity;
    }

    public boolean isAlreadyStarted() {
        LocalDateTime exerciseDateTime = LocalDateTime.of(this.date, this.startTime);
        return exerciseDateTime.isBefore(LocalDateTime.now());
    }

    public boolean isAlreadyEnded() {
        LocalTime closingTime = this.endTime != null ? this.endTime : this.startTime;
        return LocalDateTime.of(this.date, closingTime).isBefore(LocalDateTime.now());
    }

    /**
     * 연관관계 매핑 메서드
     */
    public void setParty(Party party) {
        this.party = party;
        if (party != null && !party.getExercises().contains(this)) {
            party.getExercises().add(this);
        }
    }

    public ExerciseParticipation addParticipation(Member member, ExerciseMemberShipStatus status) {
        ExerciseParticipation exerciseParticipation = ExerciseParticipation.create(member, this, status);
        this.participations.add(exerciseParticipation);
        // 신규 가입자는 항상 가장 늦게 들어오므로, 가입 직후 인원이 정원을 넘으면 곧 대기자다.
        // 승격 서비스가 createdAt 순서로 판정하는 결과와 이 전제로 일치한다.
        if (!isOverCapacity()) {
            admitToGameBoard(member);
        }
        return exerciseParticipation;
    }

    public void addGuest(Guest guest) {
        this.guests.add(guest);
        guest.setExercise(this);
        // addParticipation과 같은 전제로, 가입 직후 인원이 정원을 넘으면 대기 게스트로 본다.
        if (!isOverCapacity()) {
            admitToGameBoard(guest);
        }
    }

    /**
     * 승격된 참여 회원을 게임판 명단에 추가한다. 이미 명단에 있으면 다시 추가하지 않는다.
     *
     * @return 명단에 새로 추가했는지가 아니라, 해당 회원이 이 운동의 참여자인지 여부.
     *         참여자가 아니면 false를 반환하고 명단은 바뀌지 않는다.
     */
    public boolean admitMemberToGameBoard(Long memberId) {
        Optional<Member> participant = participations.stream()
                .map(ExerciseParticipation::getMember)
                .filter(member -> member.getId().equals(memberId))
                .findFirst();
        participant.ifPresent(this::admitToGameBoard);
        return participant.isPresent();
    }

    /**
     * 승격된 게스트를 게임판 명단에 추가한다. 이미 명단에 있으면 다시 추가하지 않는다.
     *
     * @return 명단에 새로 추가했는지가 아니라, 해당 게스트가 이 운동의 게스트인지 여부.
     *         게스트가 아니면 false를 반환하고 명단은 바뀌지 않는다.
     */
    public boolean admitGuestToGameBoard(Long guestId) {
        Optional<Guest> participant = guests.stream()
                .filter(guest -> guest.getId().equals(guestId))
                .findFirst();
        participant.ifPresent(this::admitToGameBoard);
        return participant.isPresent();
    }

    private void admitToGameBoard(Member member) {
        if (!gameBoard.hasGameBoardMember(member)) {
            gameBoard.addGameBoardMember(GameBoardMember.createFromMember(member, date));
        }
    }

    private void admitToGameBoard(Guest guest) {
        if (!gameBoard.hasGameBoardMember(guest)) {
            gameBoard.addGameBoardMember(GameBoardMember.createFromGuest(guest));
        }
    }

    public boolean removeParticipation(ExerciseParticipation exerciseParticipation) {
        this.participations.remove(exerciseParticipation);
        return this.gameBoard.removeGameBoardMember(exerciseParticipation.getMember());
    }

    public boolean removeGuest(Guest guest) {
        this.guests.remove(guest);
        return this.gameBoard.removeGameBoardMember(guest);
    }
}
