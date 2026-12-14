import { useEffect, useRef, useState } from 'react'
import {
  ArrowLeft,
  Check,
  Heart,
  Inbox,
  Package,
  Pencil,
  Plus,
  Search,
  ShoppingBag,
  Store,
  Trash2,
  UsersRound,
  X,
} from 'lucide-react'
import { Link } from 'react-router-dom'
import { api } from '../../api'
import './MarketplacePage.css'

const emptyListing = {
  listingType: 'Selling',
  productName: '',
  productType: 'Camera Equipment',
  brand: '',
  model: '',
  condition: 'Good',
  price: '',
  priceUnit: 'Per day',
  availability: '',
  location: '',
  usage: '',
  imageUrl: '',
  imageName: '',
}

const equipmentCategories = [
  'Camera Equipment',
  'Lenses',
  'Lighting',
  'Audio Equipment',
  'Grip Equipment',
  'Set Props',
  'Costumes',
  'Makeup & Hair',
  'Special Effects',
  'Drones',
  'Other',
]

const equipmentBrands = [
  'Sony',
  'Canon',
  'ARRI',
  'RED',
  'Blackmagic Design',
  'Panasonic',
  'Nikon',
  'Other',
]

const equipmentConditions = ['Good', 'Fair', 'Needs Repair']

export default function MarketplacePage() {
  const [listings, setListings] = useState([])
  const [isLoadingListings, setIsLoadingListings] = useState(true)
  const [isFormOpen, setIsFormOpen] = useState(false)
  const [listing, setListing] = useState(emptyListing)
  const [imageFile, setImageFile] = useState(null)
  const [isCustomCategory, setIsCustomCategory] = useState(false)
  const [isCustomBrand, setIsCustomBrand] = useState(false)
  const [editingListingId, setEditingListingId] = useState(null)
  const [viewingInterestsFor, setViewingInterestsFor] = useState(null)
  const [interestedProfiles, setInterestedProfiles] = useState([])
  const [isLoadingInterests, setIsLoadingInterests] = useState(false)
  const [updatingInterestId, setUpdatingInterestId] = useState(null)
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [marketplaceError, setMarketplaceError] = useState('')
  const [searchQuery, setSearchQuery] = useState('')
  const [selectedCategory, setSelectedCategory] = useState('All')
  const [selectedListingType, setSelectedListingType] = useState('All')
  const imageInputRef = useRef(null)
  const imageUrlsRef = useRef(new Set())
  const interestRequestRef = useRef(0)
  const interestListing = listings.find((item) => (
    String(item.id) === String(viewingInterestsFor)
    && item.isOwner
  ))
  const visibleListings = listings.filter((item) => {
    const query = searchQuery.trim().toLowerCase()
    const matchesQuery = !query || [
      item.productName,
      item.productType,
      item.brand,
      item.model,
      item.usage,
      item.location,
    ].some((value) => String(value || '').toLowerCase().includes(query))
    const matchesCategory = selectedCategory === 'All' || item.productType === selectedCategory
    const matchesType = selectedListingType === 'All' || item.listingType === selectedListingType
    return matchesQuery && matchesCategory && matchesType
  })

  useEffect(() => () => {
    imageUrlsRef.current.forEach((imageUrl) => URL.revokeObjectURL(imageUrl))
  }, [])

  useEffect(() => {
    let isCurrent = true
    api.getMarketplaceListings()
      .then((result) => {
        if (isCurrent) setListings(result)
      })
      .catch((error) => {
        if (isCurrent) setMarketplaceError(error.message || 'Could not load marketplace listings.')
      })
      .finally(() => {
        if (isCurrent) setIsLoadingListings(false)
      })

    return () => {
      isCurrent = false
    }
  }, [])

  function updateField(event) {
    const { name, value } = event.target
    setMarketplaceError('')
    setListing((current) => ({ ...current, [name]: value }))
  }

  function resetForm() {
    const imageIsOnSavedListing = listings.some((item) => item.imageUrl === listing.imageUrl)
    if (listing.imageUrl && !imageIsOnSavedListing) {
      URL.revokeObjectURL(listing.imageUrl)
      imageUrlsRef.current.delete(listing.imageUrl)
    }
    setListing(emptyListing)
    setImageFile(null)
    setIsCustomCategory(false)
    setIsCustomBrand(false)
    setEditingListingId(null)
    setMarketplaceError('')
    if (imageInputRef.current) imageInputRef.current.value = ''
  }

  function changeImage(event) {
    const file = event.target.files?.[0]
    if (!file) return

    const imageIsOnSavedListing = listings.some((item) => item.imageUrl === listing.imageUrl)
    if (listing.imageUrl && !imageIsOnSavedListing) {
      URL.revokeObjectURL(listing.imageUrl)
      imageUrlsRef.current.delete(listing.imageUrl)
    }

    const imageUrl = URL.createObjectURL(file)
    imageUrlsRef.current.add(imageUrl)
    setImageFile(file)
    setListing((current) => ({ ...current, imageUrl, imageName: file.name }))
  }

  function removeImage() {
    const imageIsOnSavedListing = listings.some((item) => item.imageUrl === listing.imageUrl)
    if (listing.imageUrl && !imageIsOnSavedListing) {
      URL.revokeObjectURL(listing.imageUrl)
      imageUrlsRef.current.delete(listing.imageUrl)
    }
    setImageFile(null)
    setListing((current) => ({ ...current, imageUrl: '', imageName: '' }))
    if (imageInputRef.current) imageInputRef.current.value = ''
  }

  function changeCategory(event) {
    const { value } = event.target
    setMarketplaceError('')
    setIsCustomCategory(value === 'Other')
    setListing((current) => ({ ...current, productType: value === 'Other' ? '' : value }))
  }

  function changeBrand(event) {
    const { value } = event.target
    setMarketplaceError('')
    setIsCustomBrand(value === 'Other')
    setListing((current) => ({ ...current, brand: value === 'Other' ? '' : value }))
  }

  async function submitListing(event) {
    event.preventDefault()
    setMarketplaceError('')
    setIsSubmitting(true)
    try {
      let imageUrl = listing.imageUrl
      if (imageFile) {
        const uploaded = await api.uploadMedia(imageFile, 'marketplace')
        if (!uploaded?.url) throw new Error('The image upload did not return a media URL.')
        imageUrl = uploaded.url
      }

      const listingData = { ...listing, imageUrl }
      const savedListing = editingListingId !== null
        ? await api.updateMarketplaceListing(editingListingId, listingData)
        : await api.createMarketplaceListing(listingData)

      setListings((current) => editingListingId !== null
        ? current.map((item) => item.id === editingListingId ? savedListing : item)
        : [savedListing, ...current])
      resetForm()
      setIsFormOpen(false)
    } catch (error) {
      setMarketplaceError(error.message || 'Could not save this listing.')
    } finally {
      setIsSubmitting(false)
    }
  }

  function editListing(item) {
    setListing({ ...emptyListing, ...item })
    setIsCustomCategory(!equipmentCategories.includes(item.productType))
    setIsCustomBrand(!equipmentBrands.includes(item.brand))
    setEditingListingId(item.id)
    setImageFile(null)
    setMarketplaceError('')
    setIsFormOpen(true)
    setViewingInterestsFor(null)
  }

  async function removeListing(listingId) {
    setMarketplaceError('')
    try {
      await api.deleteMarketplaceListing(listingId)
      setListings((current) => current.filter((item) => item.id !== listingId))
    } catch (error) {
      setMarketplaceError(error.message || 'Could not remove this listing.')
    }
  }

  async function addInterest(item) {
    setMarketplaceError('')
    try {
      await api.showMarketplaceInterest(item.id)
      setListings((current) => current.map((listingItem) => (
        listingItem.id === item.id
          ? { ...listingItem, interested: true, interestStatus: 'PENDING' }
          : listingItem
      )))
    } catch (error) {
      setMarketplaceError(error.message || 'Could not record your interest.')
    }
  }

  async function openInterests(item) {
    const requestId = interestRequestRef.current + 1
    interestRequestRef.current = requestId
    setViewingInterestsFor(item.id)
    setInterestedProfiles([])
    setIsLoadingInterests(true)
    setMarketplaceError('')
    try {
      const profiles = await api.getMarketplaceListingInterests(item.id)
      if (requestId === interestRequestRef.current) {
        setInterestedProfiles(profiles)
        setListings((current) => current.map((listingItem) => (
          listingItem.id === item.id
            ? { ...listingItem, interestCount: profiles.length }
            : listingItem
        )))
      }
    } catch (error) {
      if (requestId === interestRequestRef.current) {
        setMarketplaceError(error.message || 'Could not load interested profiles.')
      }
    } finally {
      if (requestId === interestRequestRef.current) setIsLoadingInterests(false)
    }
  }

  async function decideInterest(profile, decision) {
    setMarketplaceError('')
    setUpdatingInterestId(profile.interestId)
    try {
      const update = decision === 'ACCEPTED'
        ? await api.acceptMarketplaceInterest(interestListing.id, profile.interestId)
        : await api.rejectMarketplaceInterest(interestListing.id, profile.interestId)
      const rejectedIds = new Set(Array.isArray(update.rejectedInterestIds) ? update.rejectedInterestIds : [])
      setInterestedProfiles((current) => current.map((item) => {
        if (item.interestId === profile.interestId) {
          return { ...item, status: update.status }
        }
        if (update.status === 'ACCEPTED' && (rejectedIds.has(item.interestId) || item.status === 'PENDING')) {
          return { ...item, status: 'REJECTED' }
        }
        return item
      }))
    } catch (error) {
      setMarketplaceError(error.message || 'Could not update this interest.')
    } finally {
      setUpdatingInterestId(null)
    }
  }

  async function deleteInterest(profile) {
    setMarketplaceError('')
    setUpdatingInterestId(profile.interestId)
    try {
      await api.deleteMarketplaceInterest(interestListing.id, profile.interestId)
      setInterestedProfiles((current) => current.filter((item) => item.interestId !== profile.interestId))
      setListings((current) => current.map((listingItem) => (
        listingItem.id === interestListing.id
          ? { ...listingItem, interestCount: Math.max(0, (listingItem.interestCount || 1) - 1) }
          : listingItem
      )))
    } catch (error) {
      setMarketplaceError(error.message || 'Could not delete this interest.')
    } finally {
      setUpdatingInterestId(null)
    }
  }

  return (
    <section className={`marketplace-page${!isFormOpen && !interestListing ? ' is-browsing' : ''}`} aria-labelledby="marketplace-title">
      {(isFormOpen || interestListing) && <header className="marketplace-header">
        <div>
          <span className="marketplace-eyebrow">COMMUNITY EXCHANGE</span>
          <h1 id="marketplace-title">Marketplace</h1>
          <p>Discover and share equipment, props, and other items with the community.</p>
        </div>
      </header>}
      {marketplaceError && <p className="marketplace-error" role="alert">{marketplaceError}</p>}

      {isFormOpen ? (
        <form
          className="marketplace-form marketplace-create-form"
          onSubmit={submitListing}
          onInvalidCapture={() => setMarketplaceError('Please complete all required fields before sharing your listing.')}
        >
          <div className="marketplace-form-panel">
            <div className="marketplace-form-heading">
              <button
                className="marketplace-back-button"
                type="button"
                onClick={() => {
                  setIsFormOpen(false)
                  resetForm()
                }}
              >
                <ArrowLeft size={17} />
                Back to marketplace
              </button>
              <h2>{editingListingId !== null ? 'Edit listing' : 'Share your listing'}</h2>
              <p>Add the details so others know what you are offering.</p>
            </div>

            <div className="marketplace-form-grid">
              <label>
                Listing type
                <select name="listingType" value={listing.listingType} onChange={updateField}>
                  <option value="Selling">Selling</option>
                  <option value="Rental">Rental</option>
                </select>
              </label>
              <label>
                Equipment name
                <input
                  name="productName"
                  value={listing.productName}
                  onChange={updateField}
                  placeholder="e.g. Cinema camera"
                  required
                />
              </label>
              <label>
                Equipment category
                {isCustomCategory ? (
                  <input
                    name="productType"
                    value={listing.productType}
                    onChange={updateField}
                    list="marketplace-equipment-categories"
                    placeholder="Enter equipment category"
                    required
                  />
                ) : (
                  <select name="productType" value={listing.productType} onChange={changeCategory} required>
                    {equipmentCategories.map((category) => <option key={category} value={category}>{category}</option>)}
                  </select>
                )}
                {isCustomCategory && (
                  <datalist id="marketplace-equipment-categories">
                    {equipmentCategories.filter((category) => category !== 'Other').map((category) => (
                      <option key={category} value={category} />
                    ))}
                  </datalist>
                )}
              </label>
              <label>
                Brand
                {isCustomBrand ? (
                  <input
                    name="brand"
                    value={listing.brand}
                    onChange={updateField}
                    list="marketplace-equipment-brands"
                    placeholder="Enter brand"
                    required
                  />
                ) : (
                  <select name="brand" value={listing.brand} onChange={changeBrand} required>
                    <option value="">Select a brand</option>
                    {equipmentBrands.map((brand) => <option key={brand} value={brand}>{brand}</option>)}
                  </select>
                )}
                {isCustomBrand && (
                  <datalist id="marketplace-equipment-brands">
                    {equipmentBrands.filter((brand) => brand !== 'Other').map((brand) => (
                      <option key={brand} value={brand} />
                    ))}
                  </datalist>
                )}
              </label>
              <label>
                Model
                <input
                  name="model"
                  value={listing.model}
                  onChange={updateField}
                  placeholder="Model name"
                  required
                />
              </label>
              <fieldset className="marketplace-condition-field">
                <legend>Condition</legend>
                <div className="marketplace-condition-options">
                  {equipmentConditions.map((condition) => (
                    <label key={condition}>
                      <input
                        type="radio"
                        name="condition"
                        value={condition}
                        checked={listing.condition === condition}
                        onChange={updateField}
                        required
                      />
                      {condition}
                    </label>
                  ))}
                </div>
              </fieldset>
              <label>
                Price (₹)
                <input
                  name="price"
                  type="number"
                  min="0"
                  step="0.01"
                  value={listing.price}
                  onChange={updateField}
                  placeholder="Enter price"
                  required
                />
              </label>
              {listing.listingType === 'Rental' && (
                <label>
                  Price type
                  <select name="priceUnit" value={listing.priceUnit} onChange={updateField}>
                    <option value="Per hour">Per hour</option>
                    <option value="Per day">Per day</option>
                    <option value="Per week">Per week</option>
                  </select>
                </label>
              )}
              {listing.listingType === 'Rental' && (
                <label>
                  Availability
                  <select name="availability" value={listing.availability} onChange={updateField} required>
                    <option value="">Select availability</option>
                    <option value="Available Now">Available Now</option>
                    <option value="Available Soon">Available Soon</option>
                    <option value="Currently Unavailable">Currently Unavailable</option>
                  </select>
                </label>
              )}
              <label>
                Location
                <input
                  name="location"
                  value={listing.location}
                  onChange={updateField}
                  placeholder="City, state, or area"
                  required
                />
              </label>
              <label className="marketplace-usage-field">
                Usage / additional details
                <textarea
                  name="usage"
                  value={listing.usage}
                  onChange={updateField}
                  placeholder="Describe the item's usage and condition"
                  rows="3"
                  required
                />
              </label>
              <div className="marketplace-image-field">
                <label htmlFor="marketplace-item-image">Item image</label>
                <input
                  ref={imageInputRef}
                  id="marketplace-item-image"
                  type="file"
                  accept="image/*"
                  onChange={changeImage}
                />
                {listing.imageUrl && (
                  <div className="marketplace-image-preview">
                    <img src={listing.imageUrl} alt={`Preview of ${listing.imageName || 'item image'}`} />
                    <button
                      className="marketplace-image-remove"
                      type="button"
                      onClick={removeImage}
                      aria-label="Remove item image"
                      title="Remove image"
                    >
                      <X size={16} />
                    </button>
                  </div>
                )}
              </div>
            </div>

            <div className="marketplace-form-actions">
              <button
                className="marketplace-secondary-button"
                type="button"
                onClick={() => {
                  setIsFormOpen(false)
                  resetForm()
                }}
              >
                Cancel
              </button>
              <button className="marketplace-primary-button" type="submit" disabled={isSubmitting}>
                {isSubmitting ? (editingListingId !== null ? 'Saving...' : 'Sharing...') : (editingListingId !== null ? 'Save changes' : 'Share listing')}
              </button>
            </div>
            <p className="marketplace-local-note">Listings are shared with the marketplace community.</p>
          </div>

          <aside className="marketplace-live-preview" aria-label="Listing preview">
            <h2>Preview</h2>
            <div className="marketplace-preview-card">
              <div className="marketplace-preview-image">
                {listing.imageUrl
                  ? <img src={listing.imageUrl} alt="" />
                  : <div><Package size={28} /><span>Your listing preview</span></div>}
              </div>
              <div className="marketplace-preview-details">
                <span className="marketplace-listing-type">{listing.listingType}</span>
                <h3>{listing.productName || 'Your listing preview'}</h3>
                <strong>
                  {listing.price ? `₹ ${listing.price}` : 'Price will appear here'}
                  {listing.listingType === 'Rental' && listing.price ? ` / ${listing.priceUnit.toLowerCase()}` : ''}
                </strong>
                <p className="marketplace-preview-location">
                  {listing.location ? `Listed in ${listing.location}` : 'Your location will appear here'}
                </p>
                <div className="marketplace-preview-detail-list">
                  <h4>Details</h4>
                  <p>{listing.productType} · {listing.brand || 'Brand'} {listing.model || 'Model'}</p>
                  <p>Condition: {listing.condition}</p>
                  {listing.listingType === 'Rental' && listing.availability && (
                    <p>Availability: {listing.availability}</p>
                  )}
                  {listing.usage && <p>{listing.usage}</p>}
                </div>
              </div>
            </div>
          </aside>
        </form>
      ) : interestListing ? (
        <section className="marketplace-interest-page" aria-labelledby="marketplace-interest-title">
          <button
            className="marketplace-back-button"
            type="button"
            onClick={() => {
              interestRequestRef.current += 1
              setViewingInterestsFor(null)
              setIsLoadingInterests(false)
              setMarketplaceError('')
            }}
          >
            <ArrowLeft size={17} />
            Back to marketplace
          </button>
          <h2 id="marketplace-interest-title">Interested people</h2>
          <p>People interested in “{interestListing.productName}”. Only you can see this list.</p>
          {isLoadingInterests ? (
            <p className="marketplace-no-interests" role="status">Loading interested profiles…</p>
          ) : marketplaceError ? null : interestedProfiles.length ? (
            <div className="marketplace-interested-people">
              {interestedProfiles.map((profile) => (
                <article className="marketplace-interested-person" key={profile.id}>
                  <div className="marketplace-interested-avatar">
                    {profile.avatar
                      ? <img src={profile.avatar} alt="" />
                      : <span>{(profile.name || 'T').slice(0, 1).toUpperCase()}</span>}
                  </div>
                  <strong>{profile.name || 'TrueHunt Member'}</strong>
                  <Link to={`/social/${encodeURIComponent(profile.id)}/profile`}>
                    View profile
                  </Link>
                  <div className="marketplace-interest-decisions">
                    {profile.status === 'PENDING' ? (
                      <>
                        <button
                          type="button"
                          className="marketplace-accept-interest"
                          onClick={() => decideInterest(profile, 'ACCEPTED')}
                          disabled={updatingInterestId === profile.interestId}
                        >
                          <Check size={15} /> Accept
                        </button>
                        <button
                          type="button"
                          className="marketplace-reject-interest"
                          onClick={() => decideInterest(profile, 'REJECTED')}
                          disabled={updatingInterestId === profile.interestId}
                        >
                          <X size={15} /> Reject
                        </button>
                      </>
                    ) : (
                      <span className={`marketplace-interest-status is-${profile.status.toLowerCase()}`}>
                        {profile.status === 'ACCEPTED' ? 'Accepted' : 'Rejected'}
                      </span>
                    )}
                    <button
                      type="button"
                      className="marketplace-delete-interest"
                      onClick={() => deleteInterest(profile)}
                      disabled={updatingInterestId === profile.interestId}
                    >
                      <Trash2 size={15} /> Delete
                    </button>
                  </div>
                </article>
              ))}
            </div>
          ) : (
            <p className="marketplace-no-interests">No one has shown interest yet.</p>
          )}
        </section>
      ) : (
        <div className="marketplace-browse-layout">
          <aside className="marketplace-sidebar" aria-label="Marketplace filters">
            <h1 id="marketplace-title">Marketplace</h1>
            <label className="marketplace-search">
              <Search size={17} aria-hidden="true" />
              <input
                type="search"
                value={searchQuery}
                onChange={(event) => setSearchQuery(event.target.value)}
                placeholder="Search Marketplace"
                aria-label="Search marketplace listings"
              />
            </label>
            <nav className="marketplace-sidebar-nav" aria-label="Browse marketplace">
              <button
                type="button"
                className={selectedListingType === 'All' ? 'is-selected' : ''}
                onClick={() => {
                  setSelectedListingType('All')
                  setSelectedCategory('All')
                }}
              >
                <Store size={18} /> Browse all
              </button>
              <button
                type="button"
                className={selectedListingType === 'Rental' ? 'is-selected' : ''}
                onClick={() => setSelectedListingType('Rental')}
              >
                <Package size={18} /> Rentals
              </button>
              <button
                type="button"
                className={selectedListingType === 'Selling' ? 'is-selected' : ''}
                onClick={() => setSelectedListingType('Selling')}
              >
                <Inbox size={18} /> For sale
              </button>
            </nav>
            <button
              className="marketplace-sidebar-create"
              type="button"
              onClick={() => {
                resetForm()
                setIsFormOpen(true)
              }}
            >
              <Plus size={17} /> Create new listing
            </button>
            <div className="marketplace-sidebar-section marketplace-category-section">
              <h2>Categories</h2>
              <button
                className={`marketplace-category-button${selectedCategory === 'All' ? ' is-selected' : ''}`}
                type="button"
                onClick={() => setSelectedCategory('All')}
              >
                <Package size={17} /> All equipment
              </button>
              {equipmentCategories.map((category) => (
                <button
                  className={`marketplace-category-button${selectedCategory === category ? ' is-selected' : ''}`}
                  key={category}
                  type="button"
                  onClick={() => setSelectedCategory(category)}
                >
                  <Package size={17} /> {category}
                </button>
              ))}
            </div>
          </aside>

          <main className="marketplace-browse-main">
            <div className="marketplace-picks-heading">
              <h2>Today&apos;s picks</h2>
            </div>
            {visibleListings.length ? (
              <div className="marketplace-listings" aria-live="polite">
                {visibleListings.map((item) => (
                  <article className="marketplace-listing-card" key={item.id}>
                    <div className="marketplace-listing-image">
                      {item.imageUrl
                        ? <img src={item.imageUrl} alt={item.productName} />
                        : <div><Package size={34} /><span>No photo</span></div>}
                    </div>
                    <div className="marketplace-listing-copy">
                      <strong className="marketplace-listing-price">
                        ₹{item.price}{item.listingType === 'Rental' ? ` / ${item.priceUnit.toLowerCase()}` : ''}
                      </strong>
                      <h3>{item.productName}</h3>
                      <p>{item.productType} · {item.brand} {item.model}</p>
                      <p className="marketplace-listing-location">{item.location}</p>
                      <details className="marketplace-listing-details">
                        <summary>Listing details</summary>
                        <p>Condition: {item.condition}</p>
                        {item.listingType === 'Rental' && <p>Availability: {item.availability}</p>}
                        {item.usage && <p>{item.usage}</p>}
                      </details>
                      <div className="marketplace-listing-actions">
                        {item.isOwner ? (
                          <>
                            <button type="button" onClick={() => editListing(item)}>
                              <Pencil size={15} /> Edit
                            </button>
                            <button type="button" onClick={() => removeListing(item.id)}>
                              <Trash2 size={15} /> Remove
                            </button>
                            <button type="button" onClick={() => openInterests(item)}>
                              <UsersRound size={15} /> View interests ({item.interestCount || 0})
                            </button>
                          </>
                        ) : (
                          (() => {
                            const status = item.interested ? (item.interestStatus || 'PENDING').toUpperCase() : ''
                            const statusClass = status === 'ACCEPTED'
                              ? ' is-accepted'
                              : status === 'REJECTED'
                                ? ' is-rejected'
                                : ''
                            return (
                              <button
                                type="button"
                                className={`marketplace-interest-button${statusClass}`}
                                onClick={() => addInterest(item)}
                                disabled={item.interested}
                                aria-pressed={Boolean(item.interested)}
                              >
                                {status === 'ACCEPTED' ? (
                                  <>
                                    <Check size={15} /> Accepted
                                  </>
                                ) : status === 'REJECTED' ? (
                                  <>
                                    <X size={15} /> Rejected
                                  </>
                                ) : (
                                  <>
                                    <Heart size={15} />
                                    {item.interested ? 'Interested' : 'Show interest'}
                                  </>
                                )}
                              </button>
                            )
                          })()
                        )}
                      </div>
                    </div>
                  </article>
                ))}
              </div>
            ) : isLoadingListings ? (
              <p className="marketplace-loading" role="status">Loading marketplace listings…</p>
            ) : marketplaceError && listings.length === 0 ? null : (
              <div className="marketplace-empty-state">
                <span className="marketplace-empty-icon"><ShoppingBag size={25} /></span>
                <h2>{listings.length ? 'No matching listings' : 'Nothing listed yet'}</h2>
                <p>
                  {listings.length
                    ? 'Try another search or filter to see more equipment.'
                    : 'Listings shared by members will appear here. Share equipment with the community to get started.'}
                </p>
                {!listings.length && (
                  <button
                    className="marketplace-primary-button"
                    type="button"
                    onClick={() => {
                      resetForm()
                      setIsFormOpen(true)
                    }}
                  >
                    <Plus size={18} /> Create new listing
                  </button>
                )}
              </div>
            )}
          </main>
                                                                                                                                                                        </div>
      )}
    </section>
  )
}
