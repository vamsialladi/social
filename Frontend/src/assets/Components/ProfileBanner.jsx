import './ProfileBanner.css'

function ProfileBanner({ variant = 'card', imageUrl = '' }) {
  return (
    <div
      className={`profile-banner profile-banner--${variant}${imageUrl ? ' profile-banner--custom' : ''}`}
      aria-hidden="true"
    >
      {imageUrl && <img src={imageUrl} alt="" className="profile-banner-image" />}
    </div>
  )
}

export default ProfileBanner
