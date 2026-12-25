package umc.cockple.demo.domain.game.domain;

import jakarta.persistence.*;
import lombok.*;
import umc.cockple.demo.domain.exercise.domain.Guest;
import umc.cockple.demo.domain.member.domain.Member;
import umc.cockple.demo.global.common.BaseEntity;

import java.util.ArrayList;
import java.util.List;

@Entity
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Getter
public class GameBoard extends BaseEntity {

    public static final int DEFAULT_COURT_COUNT = 2;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private long revision;

    @OneToMany(mappedBy = "gameBoard", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<Court> courts = new ArrayList<>();

    @OneToMany(mappedBy = "gameBoard", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<Game> games = new ArrayList<>();

    @OneToMany(mappedBy = "gameBoard", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<GameBoardMember> gameBoardMembers = new ArrayList<>();

    public void advanceRevision() {
        revision++;
    }

    public static GameBoard create() {
        GameBoard gameBoard = GameBoard.builder().build();
        gameBoard.addDefaultCourts();
        return gameBoard;
    }

    private void addDefaultCourts() {
        for (int courtNo = 1; courtNo <= DEFAULT_COURT_COUNT; courtNo++) {
            addCourt(Court.create(this, courtNo, courtNo + "번 코트"));
        }
    }


    public void addCourt(Court court) {
        this.courts.add(court);
        court.setGameBoard(this);
    }

    public void addGame(Game game) {
        this.games.add(game);
        game.setGameBoard(this);
    }

    public void addGameBoardMember(GameBoardMember gameBoardMember) {
        this.gameBoardMembers.add(gameBoardMember);
        gameBoardMember.setGameBoard(this);
    }

    public boolean hasGameBoardMember(Member member) {
        return gameBoardMembers.stream()
                .anyMatch(gameBoardMember -> gameBoardMember.originatesFrom(member));
    }

    public boolean hasGameBoardMember(Guest guest) {
        return gameBoardMembers.stream()
                .anyMatch(gameBoardMember -> gameBoardMember.originatesFrom(guest));
    }

    public boolean removeGameBoardMember(Member member) {
        return removeGameBoardMember(gameBoardMembers.stream()
                .filter(gameBoardMember -> gameBoardMember.originatesFrom(member))
                .findFirst()
                .orElse(null));
    }

    public boolean removeGameBoardMember(Guest guest) {
        return removeGameBoardMember(gameBoardMembers.stream()
                .filter(gameBoardMember -> gameBoardMember.originatesFrom(guest))
                .findFirst()
                .orElse(null));
    }

    private boolean removeGameBoardMember(GameBoardMember gameBoardMember) {
        if (gameBoardMember == null) {
            return false;
        }
        this.gameBoardMembers.remove(gameBoardMember);
        gameBoardMember.setGameBoard(null);
        return true;
    }
}
