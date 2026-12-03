package com.example.rental.web.controller;

import com.example.rental.web.client.ReservationClient;
import java.util.UUID;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 예약 취소 폼 전송을 처리한다. */
@Controller
public class CancellationPageController {
    private final ReservationClient reservations;

    /**
     * 필요한 의존성을 받아 CancellationPageController를 생성한다.
     *
     * @param reservations 예약 API 클라이언트
     */
    public CancellationPageController(ReservationClient reservations) { this.reservations = reservations; }

    /**
     * @param id 예약 ID
     * @param redirect 오류 안내
     * @return 예약 상세 화면 주소
     */
    @PostMapping("/reservations/{id}/cancellation")
    public String cancel(@PathVariable UUID id, RedirectAttributes redirect) {
        try {
            reservations.cancel(id);
        } catch (RestClientResponseException exception) {
            redirect.addFlashAttribute("cancelNotice", "취소 요청을 완료하지 못했습니다. 현재 예약 상태와 인수 시각을 확인해 주세요.");
        } catch (RestClientException exception) {
            // 서버에 반영됐을 수도 있으므로 상세 상태를 다시 읽고 같은 예약 ID로 재시도한다.
            redirect.addFlashAttribute("cancelNotice", "취소 처리 결과를 확인하지 못했습니다. 현재 예약 상태를 확인해 주세요.");
        }
        return "redirect:/reservations/" + id;
    }
}