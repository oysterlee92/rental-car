package com.example.rental.web.controller;

import com.example.rental.web.client.ReservationClient;
import java.util.UUID;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 실제 인수·반납 버튼의 폼 전송을 처리한다. */
@Controller
public class RentalPageController {
    private final ReservationClient reservations;

    /**
     * 예약 API 클라이언트를 받는다.
     *
     * @param reservations 예약 API 호출
     */
    public RentalPageController(ReservationClient reservations) { this.reservations = reservations; }

    /**
     * 인수 요청을 전달하고 상세로 이동한다.
     *
     * @param id 예약 ID
     * @param redirect 실패 안내
     * @return 상세 화면 주소
     */
    @PostMapping("/reservations/{id}/pickup")
    public String pickUp(@PathVariable UUID id, RedirectAttributes redirect) {
        return submit(id, redirect, true);
    }

    /**
     * 반납 요청을 전달하고 상세로 이동한다.
     *
     * @param id 예약 ID
     * @param redirect 실패 안내
     * @return 상세 화면 주소
     */
    @PostMapping("/reservations/{id}/return")
    public String returnVehicle(@PathVariable UUID id, RedirectAttributes redirect) {
        return submit(id, redirect, false);
    }

    /**
     * API 응답 실패와 통신 결과 미확인을 구분한다.
     *
     * @param id 예약 ID
     * @param redirect 안내 전달
     * @param pickup 인수이면 true, 반납이면 false
     * @return 상세 화면 주소
     */
    private String submit(UUID id, RedirectAttributes redirect, boolean pickup) {
        var attribute = pickup ? "pickupNotice" : "returnNotice";
        try {
            if (pickup) {
                reservations.pickUp(id);
            } else {
                reservations.returnVehicle(id);
            }
        } catch (RestClientResponseException exception) {
            redirect.addFlashAttribute(attribute, "요청을 완료하지 못했습니다. 예약 상태와 처리 가능 시각, 차량 반납 여부를 확인해 주세요.");
        } catch (RestClientException exception) {
            // 서버에서 이미 처리했을 수 있으므로 상세 조회로 현재 상태를 확인한다.
            redirect.addFlashAttribute(attribute, "인수·반납 처리 결과를 확인하지 못했습니다. 현재 예약 상태를 확인해 주세요.");
        }
        return "redirect:/reservations/" + id;
    }
}