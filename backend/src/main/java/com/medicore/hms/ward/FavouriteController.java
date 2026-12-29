package com.medicore.hms.ward;

import com.medicore.hms.ward.FavouriteService.FavouriteRequest;
import com.medicore.hms.ward.FavouriteService.FavouriteView;
import com.medicore.hms.ward.FavouriteService.SuggestRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Prescription favourites: doctors only. The diagnosis for suggestions travels in the body, never in the address. */
@RestController
@RequestMapping("/api/favourites")
@PreAuthorize("hasRole('DOCTOR')")
public class FavouriteController {

    private final FavouriteService service;

    public FavouriteController(FavouriteService service) {
        this.service = service;
    }

    @GetMapping
    public List<FavouriteView> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    public FavouriteView get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping("/suggest")
    public List<FavouriteView> suggest(@Valid @RequestBody SuggestRequest request) {
        return service.suggest(request);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public FavouriteView create(@Valid @RequestBody FavouriteRequest request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    public FavouriteView update(@PathVariable UUID id, @Valid @RequestBody FavouriteRequest request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable UUID id) {
        service.remove(id);
    }

    @PostMapping("/{id}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    public FavouriteView copy(@PathVariable UUID id) {
        return service.copy(id);
    }

    @PostMapping("/{id}/used")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void used(@PathVariable UUID id) {
        service.used(id);
    }
}
