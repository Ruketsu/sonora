import { createContext, useContext } from "react";

export type Route =
  | { name: "home" }
  | { name: "search"; q?: string }
  | { name: "collection"; tab?: "tracks" | "playlists" | "albums" | "artists" }
  | { name: "playlist"; owner: string; kind: string }
  | { name: "chart" }
  | { name: "likes" }
  | { name: "settings"; sec?: string }
  | { name: "library" }
  | { name: "stations" }
  | { name: "downloads"; tab?: "all" | "downloaded" | "files" }
  | { name: "stats" }
  | { name: "history" }
  | { name: "album"; id: string }
  | { name: "artist"; id: string }
  | { name: "find"; q: string }
  | { name: "vk"; tab?: "mine" | "search" | "playlists" | "catalog" }
  | { name: "vkPlaylist"; ownerId: number; id: number; accessKey?: string | null; title: string; cover?: string }
  | { name: "sc"; tab?: "likes" | "playlists" | "search" }
  | { name: "scPlaylist"; id: number }
  | { name: "sp"; tab?: "likes" | "playlists" | "search" }
  | { name: "spList"; uri: string }
  | { name: "lists" }
  | { name: "repeat" }
  | { name: "myList"; id: string };

export interface Nav {
  route: Route;
  go: (r: Route) => void;
  back: () => void;
  canBack: boolean;
}

export const NavContext = createContext<Nav>({
  route: { name: "home" },
  go: () => {},
  back: () => {},
  canBack: false,
});

export const useNav = () => useContext(NavContext);
