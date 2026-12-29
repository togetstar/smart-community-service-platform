package community.pet;

import community.common.Inputs;
import community.common.RequestAccess;
import community.pet.domain.Pet;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Set;

@RestController
@RequestMapping("/me/pet")
public class PetController {
    private final RequestAccess access;
    private final PetService service;

    PetController(RequestAccess access, PetService service) {
        this.access = access;
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<Pet.View> get(HttpServletRequest request, @RequestBody(required=false) byte[] body) {
        return result(200, service.get(actor(request, body)));
    }

    @PutMapping
    public ResponseEntity<Pet.View> ensure(HttpServletRequest request, @RequestBody(required=false) byte[] body) {
        var init = service.ensure(actor(request, body));
        return result(init.created() ? 201 : 200, init.pet());
    }

    @PostMapping("/check-ins")
    public ResponseEntity<PetService.CheckIn> checkIn(HttpServletRequest request, @RequestBody(required=false) byte[] body) {
        var check = service.checkIn(actor(request, body));
        return result(check.duplicate() ? 200 : 201, check);
    }

    private long actor(HttpServletRequest request, byte[] body) {
        Inputs.queryKeys(request, Set.of());
        Inputs.requireNoBody(body);
        return access.required();
    }

    private static <T> ResponseEntity<T> result(int status, T value) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore().cachePrivate()).body(value);
    }
}
